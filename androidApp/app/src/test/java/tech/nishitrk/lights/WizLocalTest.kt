package tech.nishitrk.lights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The WiZ direct-control signer must match roomlights/wiz.py exactly. Same vector as test_wiz.py
 *  (test_signing_vector) and the iOS WizLocalTests — keep all three in step. */
class WizLocalTest {
  @Test fun signingVector() {
    val msg = WizLocal.signSetPilot(
      listOf("state" to "true", "r" to "255", "g" to "40", "b" to "10", "dimming" to "80"),
      "00112233445566778899aabbccddeeff", 1700000000L)
    val expected = "{\"method\":\"setPilot\",\"env\":\"pro\",\"params\":" +
      "{\"state\":true,\"r\":255,\"g\":40,\"b\":10,\"dimming\":80,\"sigTs\":1700000000}," +
      "\"hmac\":\"k5iLPyUweQsXtP2Qf228SSMtlVb5ROdJGBdZIl5I+nE=\"}"
    assertEquals(expected, msg)
  }

  @Test fun paramsTranslation() {
    assertEquals(listOf("state" to "false"), WizLocal.params(mapOf("state" to "OFF"), 200))
    assertEquals(
      listOf("state" to "true", "r" to "10", "g" to "20", "b" to "30", "dimming" to "100"),
      WizLocal.params(mapOf("color" to mapOf("r" to 10, "g" to 20, "b" to 30)), 255))
    // scenes/music are not translated here — they go through Frame
    assertNull(WizLocal.params(mapOf("effect" to "Ocean"), 255))
  }
}
