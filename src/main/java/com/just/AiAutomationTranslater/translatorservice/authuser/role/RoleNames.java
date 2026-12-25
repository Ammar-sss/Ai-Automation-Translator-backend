package com.just.AiAutomationTranslater.translatorservice.authuser.role;

import java.util.Locale;

public final class RoleNames {

    public static final String USER = "USER";
    public static final String ADMIN = "ADMIN";

    private static final String AUTHORITY_PREFIX = "ROLE_";

    private RoleNames() {
    }

    public static String canonicalize(String roleName) {
        String canonicalName = roleName.trim().toUpperCase(Locale.ROOT);
        while (canonicalName.startsWith(AUTHORITY_PREFIX)
                && canonicalName.length() > AUTHORITY_PREFIX.length()) {
            canonicalName = canonicalName.substring(AUTHORITY_PREFIX.length());
        }
        return canonicalName;
    }

    public static String authorityName(String roleName) {
        return AUTHORITY_PREFIX + canonicalize(roleName);
    }
}