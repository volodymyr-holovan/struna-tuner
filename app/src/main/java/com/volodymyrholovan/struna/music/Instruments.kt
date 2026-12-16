package com.volodymyrholovan.struna.music

/** A tuning: string notes as MIDI numbers, ordered from the thickest string to the thinnest. */
data class Tuning(val name: String, val notes: List<Int>, val custom: Boolean = false) {
    val label: String get() = notes.joinToString(" ") { Notes.name(it) }
}

/**
 * @param leftPegs how many pegs sit on the left side of the headstock (front view, headstock up).
 * Strings 0 until leftPegs go on the left (string 0 nearest the nut); the rest go on the right
 * (last string nearest the nut). leftPegs == strings means a one-side (Fender style) headstock.
 */
data class Instrument(
    val id: String,
    val name: String,
    val strings: Int,
    val leftPegs: Int,
    val tunings: List<Tuning>,
    val chromatic: Boolean = false,
    /** Number of frets for the chord library; 0 disables chord diagrams. */
    val frets: Int = 15,
) {
    val defaultTuning: Tuning get() = tunings.first()
}

object Instruments {
    private fun t(name: String, vararg notes: String) = Tuning(name, notes.map { Notes.parse(it)!! })

    val GUITAR6 = Instrument(
        "guitar6", "Гітара 6-струнна", 6, 3, listOf(
            t("Стандартний", "E2", "A2", "D3", "G3", "B3", "E4"),
            t("Drop D", "D2", "A2", "D3", "G3", "B3", "E4"),
            t("На півтону нижче (Eb)", "D#2", "G#2", "C#3", "F#3", "A#3", "D#4"),
            t("На тон нижче (D)", "D2", "G2", "C3", "F3", "A3", "D4"),
            t("Drop C#", "C#2", "G#2", "C#3", "F#3", "A#3", "D#4"),
            t("Drop C", "C2", "G2", "C3", "F3", "A3", "D4"),
            t("Drop B", "B1", "F#2", "B2", "E3", "G#3", "C#4"),
            t("Double Drop D", "D2", "A2", "D3", "G3", "B3", "D4"),
            t("DADGAD", "D2", "A2", "D3", "G3", "A3", "D4"),
            t("Open G", "D2", "G2", "D3", "G3", "B3", "D4"),
            t("Open D", "D2", "A2", "D3", "F#3", "A3", "D4"),
            t("Open E", "E2", "B2", "E3", "G#3", "B3", "E4"),
            t("Open A", "E2", "A2", "E3", "A3", "C#4", "E4"),
            t("Open C", "C2", "G2", "C3", "G3", "C4", "E4"),
            t("Open Dm", "D2", "A2", "D3", "F3", "A3", "D4"),
            t("Новий стандарт (NST)", "C2", "G2", "D3", "A3", "E4", "G4"),
        )
    )

    val GUITAR7 = Instrument(
        "guitar7", "Гітара 7-струнна", 7, 4, listOf(
            t("Стандартний", "B1", "E2", "A2", "D3", "G3", "B3", "E4"),
            t("Drop A", "A1", "E2", "A2", "D3", "G3", "B3", "E4"),
            t("На тон нижче (A)", "A1", "D2", "G2", "C3", "F3", "A3", "D4"),
            t("Класичний семиструнний (Open G)", "D2", "G2", "B2", "D3", "G3", "B3", "D4"),
        )
    )

    val GUITAR8 = Instrument(
        "guitar8", "Гітара 8-струнна", 8, 4, listOf(
            t("Стандартний", "F#1", "B1", "E2", "A2", "D3", "G3", "B3", "E4"),
            t("Drop E", "E1", "B1", "E2", "A2", "D3", "G3", "B3", "E4"),
        )
    )

    val GUITAR12 = Instrument(
        "guitar12", "Гітара 12-струнна", 12, 6, listOf(
            t("Стандартний", "E3", "E2", "A3", "A2", "D4", "D3", "G4", "G3", "B3", "B3", "E4", "E4"),
            t("Drop D", "D3", "D2", "A3", "A2", "D4", "D3", "G4", "G3", "B3", "B3", "E4", "E4"),
            t("На півтону нижче", "D#3", "D#2", "G#3", "G#2", "C#4", "C#3", "F#4", "F#3", "A#3", "A#3", "D#4", "D#4"),
        ), frets = 0
    )

    val BARITONE = Instrument(
        "baritone", "Баритон-гітара", 6, 3, listOf(
            t("Стандартний (B)", "B1", "E2", "A2", "D3", "F#3", "B3"),
            t("A", "A1", "D2", "G2", "C3", "E3", "A3"),
        )
    )

    val BASS4 = Instrument(
        "bass4", "Бас-гітара 4-струнна", 4, 2, listOf(
            t("Стандартний", "E1", "A1", "D2", "G2"),
            t("Drop D", "D1", "A1", "D2", "G2"),
            t("На півтону нижче", "D#1", "G#1", "C#2", "F#2"),
            t("На тон нижче (D)", "D1", "G1", "C2", "F2"),
            t("Drop C", "C1", "G1", "C2", "F2"),
        )
    )

    val BASS5 = Instrument(
        "bass5", "Бас-гітара 5-струнна", 5, 2, listOf(
            t("Стандартний", "B0", "E1", "A1", "D2", "G2"),
            t("Високий C", "E1", "A1", "D2", "G2", "C3"),
        )
    )

    val BASS6 = Instrument(
        "bass6", "Бас-гітара 6-струнна", 6, 3, listOf(
            t("Стандартний", "B0", "E1", "A1", "D2", "G2", "C3"),
        )
    )

    val UKULELE = Instrument(
        "ukulele", "Укулеле", 4, 2, listOf(
            t("Стандартний (GCEA)", "G4", "C4", "E4", "A4"),
            t("Low G", "G3", "C4", "E4", "A4"),
            t("D-стрій (ADF#B)", "A4", "D4", "F#4", "B4"),
            t("Баритон (DGBE)", "D3", "G3", "B3", "E4"),
        ), frets = 12
    )

    val MANDOLIN = Instrument(
        "mandolin", "Мандоліна", 4, 2, listOf(
            t("Стандартний (GDAE)", "G3", "D4", "A4", "E5"),
        ), frets = 12
    )

    val BANJO = Instrument(
        "banjo", "Банджо 5-струнне", 5, 2, listOf(
            t("Open G (gDGBD)", "G4", "D3", "G3", "B3", "D4"),
            t("Double C (gCGCD)", "G4", "C3", "G3", "C4", "D4"),
            t("Open D (f#DF#AD)", "F#4", "D3", "F#3", "A3", "D4"),
        ), frets = 12
    )

    val BALALAIKA = Instrument(
        "balalaika", "Балалайка (прима)", 3, 1, listOf(
            t("Стандартний (EEA)", "E4", "E4", "A4"),
        ), frets = 12
    )

    val DOMRA = Instrument(
        "domra", "Домра 3-струнна", 3, 1, listOf(
            t("Мала 3-струнна (EAD)", "E4", "A4", "D5"),
        ), frets = 12
    )

    val DOMRA4 = Instrument(
        "domra4", "Домра 4-струнна", 4, 2, listOf(
            t("Стандартний (GDAE)", "G3", "D4", "A4", "E5"),
        ), frets = 12
    )

    val CHROMATIC = Instrument(
        "chromatic", "Хроматичний (будь-який інструмент)", 0, 0,
        listOf(Tuning("Будь-яка нота", emptyList())), chromatic = true, frets = 0
    )

    val ALL = listOf(
        GUITAR6, GUITAR7, GUITAR8, GUITAR12, BARITONE,
        BASS4, BASS5, BASS6, UKULELE, MANDOLIN, BANJO, BALALAIKA, DOMRA, DOMRA4, CHROMATIC
    )

    fun byId(id: String?): Instrument = ALL.firstOrNull { it.id == id } ?: GUITAR6
}
