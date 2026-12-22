package com.handover.core.ui.form

import com.handover.core.common.result.AppError

/**
 * What is left of a form's message once the user edits a field: an answer about the old input goes,
 * being offline stays, because typing does not change it.
 */
fun AppError?.afterEdit(): AppError? = takeIf { it == AppError.Network }
