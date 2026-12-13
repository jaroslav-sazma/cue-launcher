package app.cue.conventions.watchface

object CalibrationFace {

    const val FONT = "cuesans_temp38"

    fun render(size: Int): String {
        val xml = Xml()
        val center = size / 2
        xml.element("WatchFace", "width" to size, "height" to size) {
            element("Metadata", "key" to "CLOCK_TYPE", "value" to "DIGITAL")
            element("Metadata", "key" to "PREVIEW_TIME", "value" to WatchFaceXml.PREVIEW_TIME)
            element("Scene", "backgroundColor" to "#FF000000") {
                element("PartDraw", "x" to 0, "y" to 0, "width" to size, "height" to size) {
                    element("Ellipse", "x" to center - RING, "y" to center - RING, "width" to 2 * RING, "height" to 2 * RING) {
                        element("Stroke", "color" to DIM, "thickness" to 2)
                    }
                }
                element(
                    "PartDraw",
                    "x" to center - DOT,
                    "y" to center - DOT,
                    "width" to 2 * DOT,
                    "height" to 2 * DOT,
                ) {
                    element("Gyro", "x" to "$RING * ${Tilt.tx}", "y" to "$RING * ${Tilt.ty}")
                    element("Ellipse", "x" to 0, "y" to 0, "width" to 2 * DOT, "height" to 2 * DOT) {
                        element("Fill", "color" to ACCENT)
                    }
                }
                line(size, 64, LARGE, "X %.1f", "[ACCELEROMETER_ANGLE_X]", INK)
                line(size, 124, MEDIUM, "%.1f°", Tilt.degrees("[ACCELEROMETER_ANGLE_X]"), DEGREES)
                line(size, 178, LARGE, "Y %.1f", "[ACCELEROMETER_ANGLE_Y]", INK)
                line(size, 238, MEDIUM, "%.1f°", Tilt.degrees("[ACCELEROMETER_ANGLE_Y]"), DEGREES)
                line(size, 300, SMALL, "tx %.2f", Tilt.tx, ACCENT)
                line(size, 340, SMALL, "ty %.2f", Tilt.ty, ACCENT)
            }
        }
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n$xml"
    }

    private fun Xml.line(size: Int, y: Int, fontSize: Int, format: String, expression: String, color: String) =
        element("PartText", "x" to 0, "y" to y, "width" to size, "height" to fontSize + fontSize / 3) {
            element("Text", "align" to "CENTER") {
                element("Font", "family" to FONT, "size" to fontSize, "color" to color) { template(format, expression) }
            }
        }

    private const val RING = 180
    private const val DOT = 12
    private const val LARGE = 52
    private const val MEDIUM = 40
    private const val SMALL = 30
    private const val INK = "#FFF2EEE9"
    private const val DEGREES = "#FFCBC5BE"
    private const val DIM = "#FF5A5652"
    private const val ACCENT = "#FF8FD3C4"
}
