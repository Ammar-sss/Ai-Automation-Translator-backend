package com.just.AiAutomationTranslater.translatorservice.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Response<T> {

    private int statusCode;
    private String message;
    private String errorCode;
    private T data;

    public static <T> Response<T> of(int statusCode, String message, T data) {
        return Response.<T>builder()
                .statusCode(statusCode)
                .message(message)
                .data(data)
                .build();
    }

    public static <T> Response<T> ok(T data, String message) {
        return of(200, message, data);
    }

    public static <T> Response<T> created(T data, String message) {
        return of(201, message, data);
    }

    public static Response<Void> message(int statusCode, String message) {
        return of(statusCode, message, null);
    }

    public static Response<Void> error(int statusCode, String errorCode, String message) {
        return Response.<Void>builder()
                .statusCode(statusCode)
                .errorCode(errorCode)
                .message(message)
                .build();
    }
}
