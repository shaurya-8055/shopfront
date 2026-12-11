package com.shaurya.shopfront.core.model

data class ProcessedShot(val files: Map<Int, java.io.File>, val shas: Map<Int, String>, val width: Int, val height: Int, val failed: Boolean, val millis: Long)
