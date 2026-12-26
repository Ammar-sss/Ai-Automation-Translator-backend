package com.just.AiAutomationTranslater.translatorservice.security.ratelimit;

import com.just.AiAutomationTranslater.translatorservice.common.crypto.TokenHasher;
import com.just.AiAutomationTranslater.translatorservice.common.web.ApiErrorResponseFactory;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.valves.RemoteIpValve;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class RemoteIpRateLimitIntegrationTest {

    private static final String REQUEST_PATH = "/api/v1/auth/login";
    private static final String FORWARDED_CLIENT_IP = "198.51.100.40";
    private static final String DIRECT_PEER_IP = "127.0.0.1";

    @Test
    void trustedProxyForwardedClientAddressDrivesRateLimitKey() throws Exception {
        RedisRateLimiter redisRateLimiter = rateLimiter();
        try (EmbeddedTomcat server = startServer("127\\.0\\.0\\.1", redisRateLimiter)) {
            Response response = post(server, FORWARDED_CLIENT_IP);

            assertThat(response.status()).isEqualTo(HttpServletResponse.SC_OK);
            assertThat(response.remoteAddress()).isEqualTo(FORWARDED_CLIENT_IP);
            verifyRateLimitKey(redisRateLimiter, FORWARDED_CLIENT_IP);
        }
    }

    @Test
    void untrustedDirectPeerCannotChooseRateLimitKeyWithForwardedHeader() throws Exception {
        RedisRateLimiter redisRateLimiter = rateLimiter();
        try (EmbeddedTomcat server = startServer("192\\.0\\.2\\.10", redisRateLimiter)) {
            Response response = post(server, FORWARDED_CLIENT_IP);

            assertThat(response.status()).isEqualTo(HttpServletResponse.SC_OK);
            assertThat(response.remoteAddress()).isEqualTo(DIRECT_PEER_IP);
            verifyRateLimitKey(redisRateLimiter, DIRECT_PEER_IP);
        }
    }

    private RedisRateLimiter rateLimiter() {
        RedisRateLimiter redisRateLimiter = mock(RedisRateLimiter.class);
        given(redisRateLimiter.consumeToken(anyString(), eq(10), eq(Duration.ofMinutes(1))))
                .willReturn(new RedisRateLimiter.Consumption(true, 9, 0));
        return redisRateLimiter;
    }

    private EmbeddedTomcat startServer(String internalProxies, RedisRateLimiter redisRateLimiter)
            throws Exception {
        Tomcat tomcat = new Tomcat();
        Path baseDir = Path.of("target", "remote-ip-rate-limit-test").toAbsolutePath();
        Files.createDirectories(baseDir);
        tomcat.setBaseDir(baseDir.toString());
        tomcat.setHostname(DIRECT_PEER_IP);
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("address", DIRECT_PEER_IP);

        Context context = tomcat.addContext("", baseDir.toString());
        RemoteIpValve remoteIpValve = new RemoteIpValve();
        remoteIpValve.setRemoteIpHeader("X-Forwarded-For");
        remoteIpValve.setProtocolHeader("X-Forwarded-Proto");
        remoteIpValve.setInternalProxies(internalProxies);
        context.getPipeline().addValve(remoteIpValve);

        Wrapper servlet = Tomcat.addServlet(context, "client-ip", new HttpServlet() {
            @Override
            protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
                response.setContentType("text/plain");
                response.getWriter().write(request.getRemoteAddr());
            }
        });
        servlet.setLoadOnStartup(1);
        context.addServletMappingDecoded(REQUEST_PATH, "client-ip");

        RateLimitFilter rateLimitFilter = new RateLimitFilter(
                mock(ApiErrorResponseFactory.class), redisRateLimiter, 20, 120, 30);
        FilterDef filterDef = new FilterDef();
        filterDef.setFilterName("rateLimitFilter");
        filterDef.setFilterClass(RateLimitFilter.class.getName());
        filterDef.setFilter(rateLimitFilter);
        context.addFilterDef(filterDef);
        FilterMap filterMap = new FilterMap();
        filterMap.setFilterName("rateLimitFilter");
        filterMap.addURLPattern("/*");
        context.addFilterMapBefore(filterMap);

        tomcat.start();
        return new EmbeddedTomcat(tomcat, tomcat.getConnector().getLocalPort());
    }

    private Response post(EmbeddedTomcat server, String forwardedFor) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(
                "http://" + DIRECT_PEER_IP + ":" + server.port() + REQUEST_PATH).toURL().openConnection();
        connection.setRequestMethod("POST");
        connection.setRequestProperty("X-Forwarded-For", forwardedFor);
        connection.setDoOutput(true);
        connection.getOutputStream().close();
        int status = connection.getResponseCode();
        String remoteAddress = new String(connection.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        connection.disconnect();
        return new Response(status, remoteAddress);
    }

    private void verifyRateLimitKey(RedisRateLimiter redisRateLimiter, String effectiveClientIp) {
        verify(redisRateLimiter).consumeToken(
                eq("translatorservice:ratelimit:minute:auth:" + TokenHasher.sha256(effectiveClientIp)
                        + ":" + REQUEST_PATH),
                eq(10),
                eq(Duration.ofMinutes(1)));
    }

    private record Response(int status, String remoteAddress) {
    }

    private record EmbeddedTomcat(Tomcat tomcat, int port) implements AutoCloseable {

        @Override
        public void close() throws LifecycleException {
            tomcat.stop();
            tomcat.destroy();
        }
    }
}