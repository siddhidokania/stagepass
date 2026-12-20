package com.stagepass.dto;

/** Orders for the event list. Sent as ?sort=date|price|popular (case-insensitive). */
public enum EventSort {
    /** Soonest first. */
    DATE,
    /** Cheapest starting price first. */
    PRICE,
    /** Most tickets sold first. */
    POPULAR
}
