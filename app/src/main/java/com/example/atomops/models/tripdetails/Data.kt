package com.example.atomops.models.tripdetails

data class Data(
    val crew: List<Crew>,
    val dock: Any,
    val drivers: List<Driver>,
    val holds: List<Any>,
    val incentives: List<Any>,
    val lastGateEvent: Any,
    val load: Load,
    val loaders: List<Loader>,
    val manifests: List<Manifest>,
    val nextStep: NextStep,
    val route: Route,
    val seals: List<Any>,
    val trip: Trip,
    val vehicle: Vehicle
)