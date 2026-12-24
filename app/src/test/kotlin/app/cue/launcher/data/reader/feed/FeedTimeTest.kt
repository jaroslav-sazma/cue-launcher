package app.cue.launcher.data.reader.feed

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant

class FeedTimeTest {

    @ParameterizedTest
    @CsvSource(
        "'Tue, 22 Dec 2026 08:30:00 +0100', 2026-12-22T07:30:00Z",
        "'Tue, 22 Dec 2026 08:30:00 GMT', 2026-12-22T08:30:00Z",
        "'Tue,22 Dec 2026 08:30:00 GMT', 2026-12-22T08:30:00Z",
        "'Tue 22 Dec 2026 08:30:00 EST', 2026-12-22T13:30:00Z",
        "'22 Dec 2026 08:30 +01:00', 2026-12-22T07:30:00Z",
        "'22 December 2026 08:30:00 CET', 2026-12-22T07:30:00Z",
        "'22 Dec 26 06:00 GMT', 2026-12-22T06:00:00Z",
        "'22 Dec 99 06:00 GMT', 1999-12-22T06:00:00Z",
        "'2 Jan 2026 06:00:00', 2026-01-02T06:00:00Z",
        "'Tue, 22 Dec 2026 08:30:00 +0100 (CET)', 2026-12-22T07:30:00Z",
        "'Tue, 22 Dec 2026', 2026-12-22T00:00:00Z",
        "2026-12-22T09:00:00+01:00, 2026-12-22T08:00:00Z",
        "2026-12-22T09:00:00.123456Z, 2026-12-22T09:00:00.123Z",
        "2026-12-22T09:00:00+0100, 2026-12-22T08:00:00Z",
        "2026-12-22 09:00:00, 2026-12-22T09:00:00Z",
        "2026-12-22T09:00Z, 2026-12-22T09:00:00Z",
        "2026-12-22, 2026-12-22T00:00:00Z",
    )
    fun `the times feeds write are read with their liberties`(text: String, expected: String) {
        assertEquals(Instant.parse(expected).toEpochMilli(), FeedTime.parse(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "yesterday", "Po, 21 pro 2026 10:00:00 +0100", "Tue, 32 Dec 2026 08:30:00 GMT",
            "2026-13-01T00:00:00Z", "Tue, 22 Dec 2026 08:30:00 XYZ", "2026-12-22T25:00:00Z",
        ],
    )
    fun `a time that cannot be read is no time at all`(text: String) {
        assertNull(FeedTime.parse(text))
    }
}
