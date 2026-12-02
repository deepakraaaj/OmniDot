package com.omnidot.vessel

enum class VesselShape(val label: String) {
    // Declaration order is the order of the shape picker.
    CIRCLE("Circle"),
    TARGET("Target"),
    FOOTSTEPS("Footsteps"),
    SEATED("Seated figure"),
    HEART("Heart"),
    SUNRISE("Sunrise"),
    HANDS("Hands"),
    PROFILE("Profile");

    companion object {
        fun fromStored(value: String?): VesselShape = entries.firstOrNull { it.name == value } ?: CIRCLE
    }
}

enum class ProfileVariant(val label: String) {
    MALE("Male"),
    FEMALE("Female"),
    NEUTRAL("Neutral");

    companion object {
        fun fromStored(value: String?): ProfileVariant = entries.firstOrNull { it.name == value } ?: NEUTRAL
    }
}
