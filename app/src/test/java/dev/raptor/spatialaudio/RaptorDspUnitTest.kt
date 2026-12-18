package dev.raptor.spatialaudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RaptorDspUnitTest {

    @Test
    fun parsear_retornaNullParaEntradaVaciaOInvalida() {
        assertNull(RaptorAutoEqParser.parsear(""))
        assertNull(RaptorAutoEqParser.parsear("   \n  "))
        assertNull(RaptorAutoEqParser.parsear("Texto sin formato valido de EQ"))
    }

    @Test
    fun parsear_graphicEqInterpolaYLimitaRango() {
        val texto = "GraphicEQ: 31 5.0; 1000 0.0; 16000 -4.0"
        val resultado = RaptorAutoEqParser.parsear(texto)
        assertNotNull(resultado)

        val (bandas, formato, cantidad) = resultado!!
        assertEquals("GraphicEQ", formato)
        assertEquals(3, cantidad)
        assertEquals(RaptorEngine.frecuencias.size, bandas.size)
        assertTrue("Se esperaba realce en graves", bandas.first() > 0f)
        assertTrue("Se esperaba atenuacion en agudos", bandas.last() < 0f)
        assertTrue(bandas.all { it in -12f..12f })
    }

    @Test
    fun parsear_graphicEqClampeaExtremosA12Db() {
        val alto = RaptorAutoEqParser.parsear("GraphicEQ: 20 30.0; 20000 30.0")!!
        val bajo = RaptorAutoEqParser.parsear("GraphicEQ: 20 -30.0; 20000 -30.0")!!

        val (bandasAltas, _, _) = alto
        val (bandasBajas, _, _) = bajo
        assertTrue(bandasAltas.all { it == 12f })
        assertTrue(bandasBajas.all { it == -12f })
    }

    @Test
    fun parsear_parametricEqIgnoraFiltrosOffYEvaluaRespuesta() {
        val apo = """
            Preamp: -4.2 dB
            Filter 1: ON PK Fc 63 Hz Gain 6.0 dB Q 1.0
            Filter 2: ON PK Fc 4000 Hz Gain -6.0 dB Q 1.4
            Filter 3: OFF PK Fc 1000 Hz Gain 12.0 dB Q 1.0
        """.trimIndent()

        val resultado = RaptorAutoEqParser.parsear(apo)
        assertNotNull(resultado)

        val (bandas, formato, cantidad) = resultado!!
        assertEquals("ParametricEQ", formato)
        assertEquals(2, cantidad)
        assertEquals(RaptorEngine.frecuencias.size, bandas.size)
        assertTrue(bandas.all { it in -12f..12f })
        assertTrue("Se esperaba ganancia positiva en zona grave", bandas.any { it > 0f })
        assertTrue("Se esperaba recorte negativo en zona media-alta", bandas.any { it < 0f })
    }

    @Test
    fun obtenerGanancia21EnFrecuencia_respetaZonasYCruce() {
        val prevSub = RaptorEngine.sub21Porcentaje
        val prevCruce = RaptorEngine.cruce21Hz
        try {
            RaptorEngine.sub21Porcentaje = 0
            RaptorEngine.cruce21Hz = 100
            assertEquals(0f, RaptorEngine.obtenerGanancia21EnFrecuencia(50f), 0.001f)

            RaptorEngine.sub21Porcentaje = 100
            assertEquals(6.0f, RaptorEngine.obtenerGanancia21EnFrecuencia(50f), 0.001f)
            assertEquals(1.5f, RaptorEngine.obtenerGanancia21EnFrecuencia(100f), 0.001f)
            assertEquals(-2.5f, RaptorEngine.obtenerGanancia21EnFrecuencia(200f), 0.001f)
            assertEquals(0f, RaptorEngine.obtenerGanancia21EnFrecuencia(1000f), 0.001f)
        } finally {
            RaptorEngine.sub21Porcentaje = prevSub
            RaptorEngine.cruce21Hz = prevCruce
        }
    }

    @Test
    fun calcularPreamp_respetaModoManualYMargenSub21() {
        val prevAuto = RaptorEngine.autoPreamp
        val prevManual = RaptorEngine.preampManualDb
        val prevSub = RaptorEngine.sub21Porcentaje
        val prevGanancias = RaptorEngine.ganancias.copyOf()
        try {
            RaptorEngine.autoPreamp = false
            RaptorEngine.preampManualDb = -3.5f
            assertEquals(-3.5f, RaptorEngine.calcularPreamp(), 0.001f)

            RaptorEngine.autoPreamp = true
            RaptorEngine.ganancias.fill(0f)
            RaptorEngine.sub21Porcentaje = 0
            val base = RaptorEngine.calcularPreamp()

            RaptorEngine.sub21Porcentaje = 100
            val conSub = RaptorEngine.calcularPreamp()
            assertEquals(-3.0f, conSub - base, 0.001f)
        } finally {
            RaptorEngine.autoPreamp = prevAuto
            RaptorEngine.preampManualDb = prevManual
            RaptorEngine.sub21Porcentaje = prevSub
            prevGanancias.copyInto(RaptorEngine.ganancias)
        }
    }
}
