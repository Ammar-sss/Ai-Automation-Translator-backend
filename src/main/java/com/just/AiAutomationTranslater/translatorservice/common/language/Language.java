package com.just.AiAutomationTranslater.translatorservice.common.language;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

public enum Language {

    ARABIC,
    ENGLISH,
    FRENCH,
    GERMAN,
    ITALIAN,
    SPANISH,
    RUSSIAN,
    KURDISH_SORANI,
    KURDISH_KURMANJI,
    KURDISH_BADINI,
    DUTCH;


    @JsonCreator
    public static Language from(String target) {
        if (target == null) {
            return null;
        }
        return Language.valueOf(target.toUpperCase(Locale.ROOT));
    }
}
