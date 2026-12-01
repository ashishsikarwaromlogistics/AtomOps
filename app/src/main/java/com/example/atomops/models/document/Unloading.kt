package com.example.atomops.models.document

data class Unloading(
    val dockets: List<DocketX>,
    val manifestNo: String,
    val manifestStatus: String,
    val notReceived: Int,
    val pending: Int,
    val received: Int,
    val sourceBranch: String,
    val total: Int
)