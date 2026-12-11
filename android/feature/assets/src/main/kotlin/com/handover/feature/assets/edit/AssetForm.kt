package com.handover.feature.assets.edit

import com.handover.core.model.AssetLimits

/** Why a field is not accepted. */
sealed interface FieldError {
    data object Required : FieldError
    data class TooLong(val max: Int) : FieldError
}

/** The client-side checks mirroring the server's (docs/api/assets.md), on trimmed values. */
object AssetFormValidation {
    fun required(value: String, max: Int): FieldError? = when {
        value.isBlank() -> FieldError.Required
        value.trim().length > max -> FieldError.TooLong(max)
        else -> null
    }

    fun optional(value: String, max: Int): FieldError? = if (value.trim().length > max) FieldError.TooLong(max) else null

    fun name(value: String) = required(value, AssetLimits.NAME_MAX)
    fun category(value: String) = required(value, AssetLimits.CATEGORY_MAX)

    /** Optional when adding (the server numbers it); required when editing an asset that has one. */
    fun assetTag(value: String, isRequired: Boolean) =
        if (isRequired) required(value, AssetLimits.TAG_MAX) else optional(value, AssetLimits.TAG_MAX)

    fun text(value: String) = optional(value, AssetLimits.TEXT_MAX)
    fun description(value: String) = optional(value, AssetLimits.DESCRIPTION_MAX)
}

/** Trimmed text, or null when blank (the server stores blank as null). */
internal fun String.trimmedOrNull(): String? = trim().takeIf { it.isNotEmpty() }
