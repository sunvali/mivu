package com.yakov103.mivu.pip

/** Seconds, verbatim from iOS `MivuMotion`. A one-shot reaction's lifetime must cover its 3D gesture; the flat Pip's are shorter. A test holds each to it. */
object MivuMotion {
    const val numeric = 0.25
    const val coachFollow = 0.2
    const val status = 0.18
    const val greeting = 2.8
    const val submitted = 1.0
    const val saved = 1.4
    const val reviewed = 1.9
    const val firstMealToday = 2.3
    const val dayComplete = 2.6
    const val curious = 1.8
    const val tapped = 1.4
    const val patted = 2.1
    const val welcomeBack = 2.8
    const val progressEntrance = 2.2
    const val progressRange = 1.4
    const val progressTap = 1.9
    const val feedbackLifetime = 10.0
}

/** Setup shows him as Today does. */
enum class CompanionSurface(val stance: PipStance) { Today(PipStance.Sitting), Coach(PipStance.Peeking), Progress(PipStance.Presenting) }
