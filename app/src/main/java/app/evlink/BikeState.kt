package app.evlink

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class Link { OFF, WAITING, CONNECTING, CONNECTED, NO_SIGNAL }

data class BikeState(
    val link: Link = Link.OFF,
    val message: String = "Desconnectat",
    val soc: Int? = null,
    val odoKm: Double? = null,
    val temps: List<Int?> = emptyList(),
    val unknown: Map<String, Int> = emptyMap(),
    val lastStatusMs: Long = 0L,
    val lastFrameHex: String = "",
    val log: List<String> = emptyList(),
    /** Última trama rebuda de cada tipus (versió/ordre/longitud), amb hora. */
    val frames: Map<String, String> = emptyMap(),
    val rxCount: Int = 0,
    val changes: List<String> = emptyList(),
)

/** Estat compartit entre el servei de connexió i la pantalla. */
object BikeRepo {
    /** Cua de les últimes trames rebudes (VIN emmascarat), per copiar i analitzar. */
    private val rx = ArrayDeque<String>()

    @Synchronized
    fun rxAdd(line: String) {
        rx.addLast(line)
        while (rx.size > 400) rx.removeFirst()
    }

    @Synchronized
    fun rxDump(): String = rx.joinToString("\n")

    private val _state = MutableStateFlow(BikeState())
    val state: StateFlow<BikeState> = _state.asStateFlow()

    fun update(block: (BikeState) -> BikeState) = _state.update(block)

    fun log(line: String) = _state.update {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        it.copy(log = (listOf("$t  $line") + it.log).take(60))
    }
}
