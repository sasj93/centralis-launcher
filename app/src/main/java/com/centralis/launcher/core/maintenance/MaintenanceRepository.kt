package com.centralis.launcher.core.maintenance

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A maintenance task due every [intervalKm] and/or every [intervalMonths], whichever comes first.
 * [lastServiceKm] < 0 means the driver has not told us yet when it was last done.
 */
data class MaintenanceItem(
    val id: String,
    val title: String,
    val intervalKm: Int,
    val lastServiceKm: Double,
    val intervalMonths: Int = 0,
    val lastServiceAtMs: Long = 0L,
    val note: String = ""
) {
    val isKnown: Boolean get() = lastServiceKm >= 0.0

    fun remainingKm(currentOdometerKm: Double): Double =
        if (!isKnown) Double.NaN else (lastServiceKm + intervalKm) - currentOdometerKm

    /** Days left until the time limit, or null when the item has no time limit / no date. */
    fun remainingDays(nowMs: Long = System.currentTimeMillis()): Long? {
        if (intervalMonths <= 0 || lastServiceAtMs <= 0L) return null
        val dueMs = lastServiceAtMs + intervalMonths * 30.44 * 86_400_000.0
        return ((dueMs - nowMs) / 86_400_000.0).toLong()
    }

    fun progressFraction(currentOdometerKm: Double, nowMs: Long = System.currentTimeMillis()): Float {
        if (!isKnown) return 0f
        val byKm = if (intervalKm > 0) {
            ((currentOdometerKm - lastServiceKm).coerceAtLeast(0.0) / intervalKm).toFloat()
        } else 0f
        val byTime = if (intervalMonths > 0 && lastServiceAtMs > 0L) {
            ((nowMs - lastServiceAtMs) / (intervalMonths * 30.44 * 86_400_000.0)).toFloat()
        } else 0f
        return maxOf(byKm, byTime).coerceIn(0f, 1.2f)
    }
}

/**
 * Maintenance plan of the 2013 Honda Fit 1.4 LX (L13 i-VTEC flex, 5-speed manual) under the Honda
 * Brazil normal-use schedule (revisions every 10,000 km or 12 months; fuel filter every 10,000 km
 * and iridium plugs every 60,000 km per the official "FIT 2013 - Manual de manutenção e garantia"). Hot, dusty city traffic
 * (hot, stop-and-go city driving) is "severe use" for filters and fluids, which the notes call out.
 */
object HondaFit2013Plan {
    fun items(): List<MaintenanceItem> = listOf(
        MaintenanceItem("oil", "Óleo do motor + filtro", 10_000, -1.0, 12,
            note = "Honda 10W-30 API SL • 3,6 L com filtro • não usar sintético"),
        MaintenanceItem("revision", "Revisão periódica Honda", 10_000, -1.0, 12,
            note = "Garantia de 3 anos exige revisões na rede a cada 10.000 km / 12 meses"),
        MaintenanceItem("cabin_filter", "Filtro de pó/pólen (A/C)", 10_000, -1.0, 12,
            note = "Poeira urbana: trocar antes se o A/C perder vazão"),
        MaintenanceItem("brakes", "Inspeção de freios", 10_000, -1.0, 12,
            note = "Pastilhas dianteiras, tambores traseiros e mangueiras"),
        MaintenanceItem("tires", "Rodízio e calibragem dos pneus", 10_000, -1.0, 0,
            note = "175/65 R15 • calibrar a frio pela etiqueta da coluna da porta"),
        MaintenanceItem("alignment", "Alinhamento e balanceamento", 10_000, -1.0, 12),
        MaintenanceItem("battery", "Teste de bateria e terminais", 10_000, -1.0, 12,
            note = "Repouso ≥ 12,4 V • partida não deve cair abaixo de 9,6 V"),
        MaintenanceItem("air_filter", "Filtro de ar do motor", 20_000, -1.0, 24,
            note = "Inspecionar a cada 10.000 km em uso com poeira"),
        MaintenanceItem("brake_fluid", "Fluido de freio DOT 3 / DOT 4", 40_000, -1.0, 36,
            note = "Higroscópico: troca por tempo mesmo rodando pouco"),
        MaintenanceItem("fuel_filter", "Filtro de combustível", 10_000, -1.0, 12,
            note = "Manual Honda Brasil Fit 2013: substituir a cada revisão (combustível brasileiro)"),
        MaintenanceItem("spark_plugs", "Velas de ignição (irídio)", 60_000, -1.0, 0,
            note = "Manual Honda Brasil Fit 2013: substituir a cada 60.000 km"),
        MaintenanceItem("valves", "Folga de válvulas", 40_000, -1.0, 0,
            note = "Motor frio: admissão 0,15–0,19 mm • escape 0,26–0,30 mm"),
        MaintenanceItem("mtf", "Óleo do câmbio manual (Honda MTF)", 40_000, -1.0, 0,
            note = "Inspecionar nível; trocar se engates ficarem duros"),
        MaintenanceItem("drive_belt", "Correia de acessórios", 40_000, -1.0, 0,
            note = "Inspecionar trincas e tensão (alternador/compressor A/C)"),
        MaintenanceItem("coolant", "Líquido de arrefecimento Honda Tipo 2", 100_000, -1.0, 60,
            note = "Pré-misturado, não completar com água • depois a cada 50.000 km")
    )
}

@Singleton
class MaintenanceRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs = context.getSharedPreferences("centralis_maintenance", Context.MODE_PRIVATE)
    private val keyItems = "items_json"
    private val keySchema = "schema"
    private val schemaVersion = 3

    private val _items = MutableStateFlow(loadItems())
    val items: StateFlow<List<MaintenanceItem>> = _items.asStateFlow()

    private fun loadItems(): List<MaintenanceItem> {
        val raw = prefs.getString(keyItems, null)
        val stored = if (raw.isNullOrBlank()) emptyList() else runCatching { parse(raw) }.getOrElse { emptyList() }
        val schema = prefs.getInt(keySchema, 1)
        if (schema == 2) {
            // Plan revised with the Honda Brasil manual: refresh plan items, keep what the driver entered.
            val byId = stored.associateBy { it.id }
            val merged = HondaFit2013Plan.items().map { plan ->
                byId[plan.id]?.let { plan.copy(lastServiceKm = it.lastServiceKm, lastServiceAtMs = it.lastServiceAtMs) } ?: plan
            } + stored.filter { it.id.startsWith("custom_") }
            persist(merged)
            prefs.edit().putInt(keySchema, schemaVersion).apply()
            return merged
        }
        if (schema < schemaVersion) {
            // Schema 1 shipped invented "last service" values (38.000 km...). Replace the plan with
            // the Fit 2013 one and keep only what the driver created.
            val migrated = HondaFit2013Plan.items() + stored.filter { it.id.startsWith("custom_") }
            persist(migrated)
            prefs.edit().putInt(keySchema, schemaVersion).apply()
            return migrated
        }
        return stored.ifEmpty { HondaFit2013Plan.items() }
    }

    private fun parse(raw: String): List<MaintenanceItem> {
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    MaintenanceItem(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        intervalKm = obj.getInt("intervalKm"),
                        lastServiceKm = obj.getDouble("lastServiceKm"),
                        intervalMonths = obj.optInt("intervalMonths", 0),
                        lastServiceAtMs = obj.optLong("lastServiceAtMs", 0L),
                        note = obj.optString("note", "")
                    )
                )
            }
        }
    }

    fun markCompleted(id: String, currentOdometerKm: Double) =
        setLastService(id, currentOdometerKm, System.currentTimeMillis())

    /** Registers when a task was last done (km from the cluster, date defaults to today). */
    fun setLastService(id: String, km: Double, atMs: Long = System.currentTimeMillis()) {
        save(_items.value.map {
            if (it.id == id) it.copy(lastServiceKm = km.coerceAtLeast(0.0), lastServiceAtMs = atMs) else it
        })
    }

    fun addItem(title: String, intervalKm: Int, currentOdometerKm: Double, intervalMonths: Int = 0) {
        if (title.isBlank() || intervalKm <= 0) return
        save(_items.value + MaintenanceItem(
            id = "custom_${System.currentTimeMillis()}",
            title = title.trim(),
            intervalKm = intervalKm,
            lastServiceKm = currentOdometerKm,
            intervalMonths = intervalMonths,
            lastServiceAtMs = System.currentTimeMillis()
        ))
    }

    fun removeItem(id: String) {
        save(_items.value.filterNot { it.id == id })
    }

    private fun save(list: List<MaintenanceItem>) {
        _items.value = list
        persist(list)
    }

    private fun persist(list: List<MaintenanceItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("intervalKm", item.intervalKm)
                    put("lastServiceKm", item.lastServiceKm)
                    put("intervalMonths", item.intervalMonths)
                    put("lastServiceAtMs", item.lastServiceAtMs)
                    put("note", item.note)
                }
            )
        }
        prefs.edit().putString(keyItems, arr.toString()).apply()
    }
}
