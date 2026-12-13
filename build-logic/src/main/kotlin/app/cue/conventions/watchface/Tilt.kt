package app.cue.conventions.watchface

// Trap: the runtime's ACCELEROMETER_ANGLE is not an angle but 9 × the gravity component along the
// axis in m/s², G_SCALE · sin θ (measured on the emulator), so degrees() turns it back into θ; a
// runtime that reports degrees itself takes G_SCALE = null. X grows when the 9 o'clock edge rises,
// Y when the 12 o'clock edge does. Hence both signs are −1: tx = +1 with the 3 o'clock edge towards
// the eye, ty = +1 with the 6 o'clock edge.
object Tilt {
    val G_SCALE: Double? = 88.3
    const val NEUTRAL_X = 0.0
    const val NEUTRAL_Y = 35.0
    const val SIGN_X = -1
    const val SIGN_Y = -1
    const val DEAD_ZONE = 2.0
    const val FULL_TILT = 27.0

    val tx: String get() = axis(degrees("[ACCELEROMETER_ANGLE_X]"), NEUTRAL_X, SIGN_X)
    val ty: String get() = axis(degrees("[ACCELEROMETER_ANGLE_Y]"), NEUTRAL_Y, SIGN_Y)

    fun degrees(source: String) = G_SCALE?.let { "deg(asin(clamp($source / ${it.format()}, -1, 1)))" } ?: source

    // d − clamp(d, −dead, dead) is 0 inside the dead zone and grows from 0 at its edge, so the face
    // starts moving without a jump; dividing by full − dead still reaches ±1 at full tilt. A negative
    // divisor carries the sign.
    fun axis(angle: String, neutral: Double, sign: Int): String {
        val offset = "($angle - ${neutral.format()})"
        val beyond = "($offset - clamp($offset, ${(-DEAD_ZONE).format()}, ${DEAD_ZONE.format()}))"
        return "clamp($beyond / ${(sign * (FULL_TILT - DEAD_ZONE)).format()}, -1, 1)"
    }
}
