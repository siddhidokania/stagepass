package com.stagepass.dto;

import java.util.List;

/** What the filter bar should offer: only cities and categories that actually have upcoming events. */
public record FilterOptionsResponse(List<Option> cities, List<Option> categories) {

    /**
     * @param value what to send back as the filter value (e.g. "COMEDY")
     * @param label what to show the user (e.g. "Comedy")
     * @param count how many upcoming events match
     */
    public record Option(String value, String label, long count) {
    }
}
