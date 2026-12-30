package com.just.AiAutomationTranslater.translatorservice.common.web;

import java.util.Set;

public final class ApiPaths {

    public static final String API_V1 = "/api/v1";
    public static final String ACTUATOR_HEALTH = "/actuator/health";
    public static final String ACTUATOR_HEALTH_PATTERN = "/actuator/health/**";
    public static final String ERROR = "/error";
    public static final String TRANSLATE = API_V1 + "/translate";
    public static final String TTS = API_V1 + "/tts";
    public static final String VOCABULARY = API_V1 + "/vocabulary";
    public static final String ADMIN = API_V1 + "/admin";
    public static final String ROLES = API_V1 + "/roles";

    public static final class Auth {
        public static final String BASE = API_V1 + "/auth";
        public static final String LOGIN_PATH = "/login";
        public static final String REGISTER_PATH = "/register";
        public static final String REFRESH_PATH = "/refresh";
        public static final String LOGOUT_PATH = "/logout";
        public static final String VERIFY_EMAIL_PATH = "/verify-email";
        public static final String RESEND_VERIFICATION_PATH = "/resend-verification";
        public static final String PASSWORD_FORGOT_PATH = "/password/forgot";
        public static final String PASSWORD_RESET_PATH = "/password/reset";
        public static final String SOCIAL_NONCE_PATH = "/social/nonce";
        public static final String SOCIAL_PATH = "/social";
        public static final String SOCIAL_LINK_PATH = "/social/link";
        public static final String LOGIN = BASE + LOGIN_PATH;
        public static final String REGISTER = BASE + REGISTER_PATH;
        public static final String REFRESH = BASE + REFRESH_PATH;
        public static final String LOGOUT = BASE + LOGOUT_PATH;
        public static final String VERIFY_EMAIL = BASE + VERIFY_EMAIL_PATH;
        public static final String RESEND_VERIFICATION = BASE + RESEND_VERIFICATION_PATH;
        public static final String PASSWORD_FORGOT = BASE + PASSWORD_FORGOT_PATH;
        public static final String PASSWORD_RESET = BASE + PASSWORD_RESET_PATH;
        public static final String SOCIAL_NONCE = BASE + SOCIAL_NONCE_PATH;
        public static final String SOCIAL = BASE + SOCIAL_PATH;
        public static final String SOCIAL_LINK = BASE + SOCIAL_LINK_PATH;
        public static final Set<String> PUBLIC_POST_PATHS = Set.of(
                LOGIN,
                REGISTER,
                REFRESH,
                LOGOUT,
                VERIFY_EMAIL,
                RESEND_VERIFICATION,
                PASSWORD_FORGOT,
                PASSWORD_RESET,
                SOCIAL_NONCE,
                SOCIAL);

        private Auth() {
        }
    }

    public static final class Users {
        public static final String BASE = API_V1 + "/users";
        public static final String ME_PATH = "/me";
        public static final String ME_PASSWORD_PATH = ME_PATH + "/password";
        public static final String ME = BASE + ME_PATH;
        public static final String ME_PASSWORD = BASE + ME_PASSWORD_PATH;

        private Users() {
        }
    }

    public static final class Tts {
        public static final String SYNTHESIZE_PATH = "/synthesize";
        public static final String SYNTHESIZE = TTS + SYNTHESIZE_PATH;

        private Tts() {
        }
    }

    public static final class Vocabulary {
        public static final String MATCH_PATH = "/match";
        public static final String TERM_ID_PATH = "/{id}";
        public static final String MATCH = VOCABULARY + MATCH_PATH;
        public static final String TERM_ID = VOCABULARY + TERM_ID_PATH;

        private Vocabulary() {
        }
    }

    public static final class Admin {
        public static final String ALL_PATH = "/all";
        public static final String USER_ID_PATH = "/{id}";
        public static final String DEACTIVATE_ID_PATH = "/{id}/deactivate";
        public static final String ACTIVATE_ID_PATH = "/{id}/activate";
        public static final String DEACTIVATE_PATH = "/deactivate";
        public static final String USER_ROLE_PATH = "/{id}/roles/{roleId}";

        private Admin() {
        }
    }

    public static final class Roles {
        public static final String ROLE_ID_PATH = "/{id}";
        public static final String ROLE_NAME_PATH = "/name/{name}";

        private Roles() {
        }
    }

    private ApiPaths() {
    }
}