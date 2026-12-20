package com.stagepass.model;

public enum DiscountType {
    /** discount_value is a percentage of the order, e.g. 15 means 15% off. */
    PERCENT,
    /** discount_value is a fixed amount in rupees, e.g. 200 means ₹200 off. */
    FLAT
}
