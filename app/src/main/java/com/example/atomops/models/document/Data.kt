package com.example.atomops.models.document

data class Data(
    val branch: String,
    val loading: List<Loading>,
    val tripNo: String,
    val unloading: List<Unloading>
)