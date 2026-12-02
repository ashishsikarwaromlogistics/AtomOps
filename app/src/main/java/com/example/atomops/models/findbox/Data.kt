package com.example.atomops.models.findbox

import com.example.atomops.models.bulkids.Result

data class Data(
    val dockets: List<Docket>,
    val results: List<Result>
)