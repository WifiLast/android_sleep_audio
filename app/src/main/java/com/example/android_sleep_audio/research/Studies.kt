package com.example.android_sleep_audio.research

/** How well a finding is supported, shown as a label on each study card. */
enum class Evidence(val label: String) {
    PROMISING("Possibly helpful"),
    MIXED("Mixed or weak"),
}

data class Study(
    val title: String,
    val evidence: Evidence,
    val finding: String,
    val limitation: String,
    /** What Sleep Audio does because of this finding. */
    val inThisApp: String,
)

/** Research on sound and sleep that shaped the app's features. */
object Studies {

    const val SUMMARY =
        "Very slow rhythms (about 0.25–4 Hz, like deep-sleep brain waves) helped most clearly, " +
            "but only when they were timed to the sleeper's own brain activity with lab equipment. " +
            "Results for binaural beats and white or pink noise are mixed."

    const val LOUDNESS_GUIDE =
        "The WHO advises under 30 dB(A) inside the bedroom at night. That is about the level of a " +
            "quiet whisper. As a rule of thumb, sleep audio should be just audible from your pillow " +
            "and not understandable from across the room."

    val ALL = listOf(
        Study(
            title = "Sound pulses timed to slow waves (Ngo 2013; Northwestern 2017)",
            evidence = Evidence.PROMISING,
            finding = "Short pink-noise pulses fired in sync with each sleeper's slow brain waves " +
                "(below 1 Hz) deepened slow-wave sleep and improved memory. Mistimed pulses did " +
                "nothing.",
            limitation = "Needs live EEG measurement; a phone app cannot reproduce it.",
            inThisApp = "Not included: it needs EEG timing, and untimed pulses are sudden sounds that can disturb sleep.",
        ),
        Study(
            title = "Delta binaural beats (pilot 2022; 3 Hz beat study)",
            evidence = Evidence.MIXED,
            finding = "Small studies reported better sleep quality or faster deep sleep with " +
                "0–3 Hz beats (e.g. 250 Hz left, 253 Hz right ear). A 2023 review of 14 studies " +
                "could not confirm that the beats change brain waves at all.",
            limitation = "20–24 participants, no placebo group, needs headphones.",
            inThisApp = "Sounds tab: delta binaural beat (250 Hz / 253 Hz), quiet and with automatic stop. Needs headphones.",
        ),
        Study(
            title = "White and pink noise as sleep aids (reviews 2021 and 2022)",
            evidence = Evidence.MIXED,
            finding = "Positive results in about 33% of white-noise and 82% of pink-noise studies, " +
                "but methods varied too much for strong conclusions. No short-term harms found.",
            limitation = "Review of 34 and 38 heterogeneous studies.",
            inThisApp = "Sounds tab: white and pink noise, played quietly through Extra quiet and stopping by themselves.",
        ),
    )
}
