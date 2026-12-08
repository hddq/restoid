package io.github.hddq.restoid.model

import kotlinx.serialization.Serializable

@Serializable
data class CustomDirectory(
    val uri: String,
    val isSelected: Boolean = true
)
