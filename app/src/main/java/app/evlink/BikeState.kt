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
    /** Valor cru (u16, bytes 33-34) del qual deduïm la marxa P/D (provisional). */
    val gearRaw: Int? = null,
)

/** Estat compartit entre el servei de connexió i la pantalla. */
object BikeRepo {
    /** Cua de les últimes trames rebudes (VIN emmascarat), per copiar i analitzar. */
    private val rx = ArrayDeque<String>()

    @Synchronized
    fun rxAdd(line: String) {
        rx.addLast(line)
        while (rx.size > 2000) rx.removeFirst()
    }

    @Synchronized
    fun rxDump(): String = rx.joinToString("\n")

    /** Afegeix una línia al registre de canvis (més recent primer). */
    fun addChanges(lines: List<String>) {
        if (lines.isEmpty()) return
        _state.update { it.copy(changes = (lines.reversed() + it.changes).take(1500)) }
    }

    /** Marca manual de l'usuari ("P posada", "SPORT"…) dins el registre de canvis. */
    fun mark(label: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        addChanges(listOf("$t ★ $label"))
    }

    fun clearChanges() = _state.update { it.copy(changes = emptyList()) }

    /** Tots els canvis i marques, de més antic a més nou, per copiar. */
    fun changesDump(): String = _state.value.changes.reversed().joinToString("\n")

    private val _state = MutableStateFlow(BikeState())
    val state: StateFlow<BikeState> = _state.asStateFlow()

    fun update(block: (BikeState) -> BikeState) = _state.update(block)

    fun log(line: String) = _state.update {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        it.copy(log = (listOf("$t  $line") + it.log).take(60))
    }
}
