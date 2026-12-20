package com.stagepass.config;

import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;

class DataSeederTest {

    @Test
    void scaledPricesRoundToTheNearestTenRupees() {
        assertThat(DataSeeder.priceFor("A", 1.0)).isEqualByComparingTo("2500");
        assertThat(DataSeeder.priceFor("E", 0.3)).isEqualByComparingTo("240");
        assertThat(DataSeeder.priceFor("B", 0.7)).isEqualByComparingTo("1050");
    }

    @Test
    void catalogueTitlesAreUniqueBecauseTheyAreTheSeedKey() {
        var titles = DataSeeder.CATALOGUE.stream().map(DataSeeder.SeedEvent::title).toList();
        assertThat(new HashSet<>(titles)).hasSameSizeAs(titles);
    }
}
