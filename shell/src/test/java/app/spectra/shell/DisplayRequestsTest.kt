package app.spectra.shell

import org.junit.Assert.*
import org.junit.Test

class DisplayRequestsTest {
    @Test fun displaySettingsRespectUserAndRanges() {
        val fields = DisplayRequests.args("put","reduce_bright_colors_level",28,10)
        assertArrayEquals(arrayOf("/system/bin/settings","--user","10","put","secure",
            "reduce_bright_colors_level","28"), fields)
        assertEquals("system", DisplayRequests.args("get","vividness_intensity",null,0)[4])
        assertThrows(IllegalArgumentException::class.java) {
            DisplayRequests.args("put","vividness_intensity",3,0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DisplayRequests.args("delete","blue_light_filter",null,0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            DisplayRequests.args("get","unrelated",null,0)
        }
    }

    @Test fun layerTargetAndIntensityAreExplicit() {
        assertArrayEquals(arrayOf("/system/bin/cmd","color_display","set-layer-saturation","10",
            "app.spectra","com.example.video"),DisplayRequests.args("layer","com.example.video",10,0))
        assertThrows(IllegalArgumentException::class.java) { DisplayRequests.args("layer","",10,0) }
        assertThrows(IllegalArgumentException::class.java) { DisplayRequests.args("reduce",null,101,0) }
    }
}
