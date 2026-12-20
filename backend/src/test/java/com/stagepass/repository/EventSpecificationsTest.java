package com.stagepass.repository;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EventSpecificationsTest {

    @Test
    void likeWildcardsInSearchTextAreEscaped() {
        assertThat(EventSpecifications.escapeLike("50% off_now")).isEqualTo("50\\% off\\_now");
        assertThat(EventSpecifications.escapeLike("back\\slash")).isEqualTo("back\\\\slash");
        assertThat(EventSpecifications.escapeLike("comedy")).isEqualTo("comedy");
    }
}
