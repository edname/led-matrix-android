package io.github.edname.ledmatrix.proto

/**
 * What a strip says about itself before connecting: its Bluetooth name and advertisement.
 * LOY SPACE strips send only a name; the CoolLED family (vendor app CoolLED1248) also sends size, colours and version.
 */
data class Strip(
    val family: Family, val name: String, val model: String,
    val width: Int = 0, val height: Int = 0, val colors: Colors? = null, val version: Int? = null,
) {
    enum class Family { LOY, COOLLED }
    enum class Colors(val label: String) { ONE("one colour"), SEVEN("7 colours"), FULL("full colour") }

    /** Models this app can control. */
    val supported get() = family == Family.LOY || isCoolLedU
    /** Of the CoolLED family only this model was tried; the others have different commands. */
    val isCoolLedU get() = model == "CoolLEDU" && colors == Colors.FULL && width in 8..512 && height in 8..64

    val size get() = if (width > 0) "$width×$height" else null

    companion object {
        /** Longer names first: "CoolLEDUX" also starts with "CoolLEDU". */
        private val COOLLED = listOf(
            "CoolLEDUX", "CoolLEDU", "CoolLEDX", "CoolLEDS", "CoolLEDM", "CoolLEDA", "CoolLED536", "CoolLED",
            "iLedClock", "iLedBike", "iLedCar", "iLedFitness", "iLedHatC", "iLedHat", "iLedOpen", "iLcdHat", "iDevilEyes",
        )

        /**
         * @param maker manufacturer data entries without their two ID bytes (CoolLED strips put a device number there)
         * @return null if this is not a known LED strip. The service FFF0 alone proves nothing: many gadgets use it.
         */
        fun identify(name: String?, maker: List<ByteArray>): Strip? {
            if (name == null) return null
            if (LOY_NAME.matches(name)) return Strip(Family.LOY, name, "LOY SPACE")
            val model = COOLLED.firstOrNull { name.startsWith(it, ignoreCase = true) } ?: return null
            // ff, 5 bytes, rows, columns (2, big endian), colour type, version
            val d = maker.firstOrNull { it.size >= 11 } ?: return Strip(Family.COOLLED, name, model)
            fun u(i: Int) = d[i].toInt() and 0xFF
            val colors = when (u(9)) { 0 -> Colors.ONE; 1 -> Colors.SEVEN; 2, 3, 4 -> Colors.FULL; else -> null }
            return Strip(Family.COOLLED, name, model, u(7) * 256 + u(8), u(6), colors, u(10))
        }

        private val LOY_NAME = Regex("(YS|TL).*")
    }
}
