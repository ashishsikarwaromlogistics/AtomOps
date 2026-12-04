package com.example.atomops.models.tripdetails

data class Crew(
    val branch: String,
    val loaders: List<String>,
    val unloaders: List<Any>
)