package com.omnidot.vessel

enum class VesselShape(val label: String) {
    CIRCLE("Circle"),
    PROFILE("Profile"),
    HEART("Heart"),
    SUNRISE("Sunrise"),
    HANDS("Hands"),
    FOOTSTEPS("Footsteps"),
    SEATED("Seated figure"),
    TARGET("Target");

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
