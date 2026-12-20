package com.stagepass.model;

/** What kind of night out an event is. Stored as text (see the ck_events_category CHECK in V3). */
public enum EventCategory {
    MUSIC("Music"),
    COMEDY("Comedy"),
    THEATRE("Theatre"),
    SPORTS("Sports"),
    WORKSHOP("Workshops");

    private final String label;

    EventCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
