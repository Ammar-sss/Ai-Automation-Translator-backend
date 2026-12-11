package com.just.AiAutomationTranslater.translatorservice.common.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class MaxUtf8BytesValidatorTest {

    private MaxUtf8BytesValidator validator;

    @BeforeEach
    void setUp() {
        MaxUtf8Bytes constraint = mock(MaxUtf8Bytes.class);
        given(constraint.value()).willReturn(4);
        validator = new MaxUtf8BytesValidator();
        validator.initialize(constraint);
    }

    @Test
    void isValid_acceptsNullAndValuesAtUtf8ByteLimit() {
        assertThat(validator.isValid(null, null)).isTrue();
        assertThat(validator.isValid("abcd", null)).isTrue();
        assertThat(validator.isValid("éé", null)).isTrue();
        assertThat(validator.isValid("😀", null)).isTrue();
    }

    @Test
    void isValid_rejectsValuesExceedingUtf8ByteLimit() {
        assertThat(validator.isValid("abcde", null)).isFalse();
        assertThat(validator.isValid("😀a", null)).isFalse();
    }
}