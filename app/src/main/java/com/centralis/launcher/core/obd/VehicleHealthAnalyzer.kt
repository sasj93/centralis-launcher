package com.centralis.launcher.core.obd

import kotlin.math.abs

enum class HealthStatus(val label: String) {
    EXCELLENT("Excelente"),
    GOOD("Saudável"),
    ATTENTION("Atenção"),
    CRITICAL("Crítico")
}

data class VehicleHealthAlert(
    val id: String,
    val severity: HealthSeverity,
    val subsystem: String,
    val title: String,
    val detail: String,
    val action: String
)

data class SubsystemHealth(
    val name: String,
    val status: HealthStatus,
    val summary: String
)

data class VehicleHealthReport(
    val overallScore: Int = 100,
    val overallStatus: HealthStatus = HealthStatus.EXCELLENT,
    val alerts: List<VehicleHealthAlert> = emptyList(),
    val subsystems: List<SubsystemHealth> = emptyList()
) {
    val criticalCount: Int get() = alerts.count { it.severity == HealthSeverity.CRITICAL }
    val warningCount: Int get() = alerts.count { it.severity == HealthSeverity.WARNING }
}

/**
 * Proactive automotive health diagnostic engine analyzing temperatures, charging voltage,
 * fuel trims (STFT/LTFT), MIL state, confirmed/pending DTCs, and driving stress.
 */
object VehicleHealthAnalyzer {

    fun analyze(state: ObdState): VehicleHealthReport {
        if (state.status != ObdConnectionStatus.CONNECTED && state.status != ObdConnectionStatus.SIMULATING) {
            return VehicleHealthReport(
                overallScore = 100,
                overallStatus = HealthStatus.GOOD,
                alerts = emptyList(),
                subsystems = listOf(
                    SubsystemHealth("Motor & Combustão", HealthStatus.GOOD, "Aguardando conexão com WF02H4"),
                    SubsystemHealth("Arrefecimento", HealthStatus.GOOD, "Sem leitura ativa"),
                    SubsystemHealth("Bateria & Alternador", HealthStatus.GOOD, "Sem leitura ativa"),
                    SubsystemHealth("Injeção & Mistura", HealthStatus.GOOD, "Sem leitura ativa"),
                    SubsystemHealth("Emissões & DTC", HealthStatus.GOOD, "Sem leitura ativa")
                )
            )
        }

        val alerts = mutableListOf<VehicleHealthAlert>()
        var penalty = 0

        // 1. Arrefecimento (Coolant & Oil)
        var coolingStatus = HealthStatus.EXCELLENT
        val coolantSummary: String
        when {
            state.coolantTempC >= 110 -> {
                coolingStatus = HealthStatus.CRITICAL
                penalty += 45
                alerts += VehicleHealthAlert(
                    id = "coolant_critical",
                    severity = HealthSeverity.CRITICAL,
                    subsystem = "Arrefecimento",
                    title = "SUPERAQUECIMENTO (${state.coolantTempC}°C)",
                    detail = "No Fit 1.4 o normal é 85–95°C com a ventoinha ligando perto de 98°C. Acima de 110°C há risco à junta do cabeçote.",
                    action = "Estacione em local seguro, desligue o A/C e verifique ventoinha e nível de água."
                )
                coolantSummary = "${state.coolantTempC}°C • Superaquecimento"
            }
            state.coolantTempC >= 104 -> {
                coolingStatus = HealthStatus.ATTENTION
                penalty += 18
                alerts += VehicleHealthAlert(
                    id = "coolant_warn",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Arrefecimento",
                    title = "Temperatura Elevada (${state.coolantTempC}°C)",
                    detail = "Acima da faixa do Fit (85–95°C). A ventoinha deveria estar segurando a temperatura.",
                    action = "Confira se a ventoinha gira, o nível no reservatório (Honda Tipo 2) e a tampa do radiador."
                )
                coolantSummary = "${state.coolantTempC}°C • Elevada"
            }
            state.coolantTempC in 1..55 && state.rpm > 3200 -> {
                coolingStatus = HealthStatus.ATTENTION
                penalty += 8
                alerts += VehicleHealthAlert(
                    id = "cold_high_rpm",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Motor & Combustão",
                    title = "Giro Alto com Motor Frio (${state.coolantTempC}°C)",
                    detail = "${state.rpm} RPM antes do motor atingir temperatura ideal de lubrificação.",
                    action = "Mantenha abaixo de 2.800 RPM até atingir 75°C."
                )
                coolantSummary = "${state.coolantTempC}°C • Aquecendo"
            }
            state.coolantTempC in 1..74 && state.runTimeSeconds > 900 && state.speedKmh >= 50 -> {
                coolingStatus = HealthStatus.ATTENTION
                penalty += 6
                alerts += VehicleHealthAlert(
                    id = "thermostat_open",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Arrefecimento",
                    title = "Motor Não Aquece (${state.coolantTempC}°C após ${state.runTimeSeconds / 60} min)",
                    detail = "Rodando a ${state.speedKmh} km/h o Fit já deveria estar acima de 80°C. Sintoma clássico de válvula termostática presa aberta (antecede o P0128).",
                    action = "Avaliar troca da válvula termostática: motor frio aumenta o consumo, principalmente no etanol."
                )
                coolantSummary = "${state.coolantTempC}°C • Não aquece"
            }
            state.coolantTempC in 75..98 -> {
                coolantSummary = "${state.coolantTempC}°C • Faixa normal do Fit"
            }
            state.coolantTempC > 0 -> {
                coolantSummary = "${state.coolantTempC}°C • " + if (state.coolantTempC < 75) "Aquecendo" else "Ventoinha deve atuar"
            }
            else -> {
                coolantSummary = "Sem leitura"
            }
        }

        if ((state.oilTempC ?: 0) >= 125) {
            coolingStatus = HealthStatus.CRITICAL
            penalty += 25
            alerts += VehicleHealthAlert(
                id = "oil_hot",
                severity = HealthSeverity.CRITICAL,
                subsystem = "Arrefecimento",
                title = "Óleo do Motor Muito Quente (${state.oilTempC}°C)",
                detail = "Óleo acima de 125°C perde viscosidade de proteção.",
                action = "Reduza a carga do motor e verifique nível do óleo."
            )
        }

        // 2. Bateria & Alternador
        val voltage = state.ecuVoltage ?: state.batteryVoltage
        var electricalStatus = HealthStatus.EXCELLENT
        val electricalSummary: String
        when {
            voltage in 1f..11.7f && state.rpm < 300 -> {
                electricalStatus = HealthStatus.CRITICAL
                penalty += 25
                alerts += VehicleHealthAlert(
                    id = "batt_low",
                    severity = HealthSeverity.CRITICAL,
                    subsystem = "Elétrica",
                    title = "Bateria Fraca (${String.format("%.1f", voltage)}V)",
                    detail = "Tensão em repouso abaixo de 11.8V indica bateria descarregada ou fim de vida útil.",
                    action = "Teste a bateria antes de parar em local sem apoio."
                )
                electricalSummary = "${String.format("%.1f", voltage)}V • Bateria fraca"
            }
            voltage in 1f..12.2f && state.rpm > 650 -> {
                electricalStatus = HealthStatus.CRITICAL
                penalty += 30
                alerts += VehicleHealthAlert(
                    id = "alt_low",
                    severity = HealthSeverity.CRITICAL,
                    subsystem = "Elétrica",
                    title = "Alternador Não Está Carregando (${String.format("%.1f", voltage)}V)",
                    detail = "Mesmo com o controle de carga Honda (ELD), que baixa a tensão para ~12,5–13V em cruzeiro, abaixo de 12,2V a bateria está descarregando.",
                    action = "Verifique correia de acessórios e regulador do alternador."
                )
                electricalSummary = "${String.format("%.1f", voltage)}V • Falha carga"
            }
            voltage in 1f..12.3f && state.rpm < 300 -> {
                electricalStatus = HealthStatus.ATTENTION
                penalty += 8
                alerts += VehicleHealthAlert(
                    id = "batt_weak",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Elétrica",
                    title = "Bateria com Carga Parcial (${String.format("%.1f", voltage)}V)",
                    detail = "Em repouso uma bateria cheia marca 12,6V ou mais. Entre 11,8 e 12,3V ela está perto de 50–75% de carga.",
                    action = "Rode mais de 20 minutos ou faça uma recarga lenta; se repetir, teste a bateria."
                )
                electricalSummary = "${String.format("%.1f", voltage)}V • Carga parcial"
            }
            voltage > 15.1f -> {
                electricalStatus = HealthStatus.CRITICAL
                penalty += 30
                alerts += VehicleHealthAlert(
                    id = "alt_over",
                    severity = HealthSeverity.CRITICAL,
                    subsystem = "Elétrica",
                    title = "Sobretensão no Alternador (${String.format("%.1f", voltage)}V)",
                    detail = "Tensão acima de 15.1V pode danificar módulos eletrônicos e bateria.",
                    action = "Inspecione o regulador de voltagem imediatamente."
                )
                electricalSummary = "${String.format("%.1f", voltage)}V • Sobretensão"
            }
            voltage > 1f && state.rpm > 650 && voltage < 13.2f -> {
                electricalSummary = "${String.format("%.1f", voltage)}V • Carga econômica Honda (ELD)"
            }
            voltage > 1f -> {
                electricalSummary = "${String.format("%.1f", voltage)}V • Estável"
            }
            else -> {
                electricalSummary = "Sem leitura"
            }
        }

        // 3. Injeção & Mistura (STFT / LTFT)
        // Honda Fit GE6 (Brazil) does not publish LTFT (PID 0107): judge the mixture by STFT alone then.
        if (state.supportedPidHexList.isNotEmpty() && "0107" !in state.supportedPidHexList && state.ltftB1Percent != 0f) {
            return analyze(state.copy(ltftB1Percent = 0f))
        }
        val combinedTrim = abs(state.stftB1Percent + state.ltftB1Percent)
        var fuelStatus = HealthStatus.EXCELLENT
        val fuelSummary: String
        when {
            abs(state.ltftB1Percent) > 15f || combinedTrim > 22f -> {
                fuelStatus = HealthStatus.ATTENTION
                penalty += 16
                val dir = if (state.ltftB1Percent > 0f) "pobre (ECU enriquecendo)" else "rica (ECU empobrecendo)"
                alerts += VehicleHealthAlert(
                    id = "trim_anomaly",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Injeção & Mistura",
                    title = "Desvio de Mistura Ar/Combustível",
                    detail = "LTFT em ${String.format("%+.1f", state.ltftB1Percent)}% indica mistura $dir. No Fit flex a ECU reaprende a proporção etanol/gasolina pela sonda nos primeiros km após abastecer, então desvio logo após trocar de combustível é normal.",
                    action = if (state.ltftB1Percent > 0f) "Se persistir após 20 km: entrada falsa de ar (mangueiras do coletor/PCV), bomba ou filtro de combustível, bicos sujos."
                        else "Se persistir após 20 km: bico gotejando, sensor MAP, sonda lenta ou combustível adulterado."
                )
                fuelSummary = "LTFT ${String.format("%+.1f", state.ltftB1Percent)}% • Desvio"
            }
            abs(state.ltftB1Percent) > 10f -> {
                fuelStatus = HealthStatus.GOOD
                alerts += VehicleHealthAlert(
                    id = "trim_watch",
                    severity = HealthSeverity.INFO,
                    subsystem = "Injeção & Mistura",
                    title = "Correção de Mistura em Observação (LTFT ${String.format("%+.1f", state.ltftB1Percent)}%)",
                    detail = "A faixa saudável é ±10%. Pode ser a ECU flex se adaptando a um abastecimento recente.",
                    action = "Reavalie depois de rodar uns 20 km com o mesmo combustível."
                )
                fuelSummary = "LTFT ${String.format("%+.1f", state.ltftB1Percent)}% • Adaptando"
            }
            else -> {
                val ltftKnown = state.supportedPidHexList.isEmpty() || "0107" in state.supportedPidHexList
                fuelSummary = "STFT ${String.format("%+.1f", state.stftB1Percent)}%" +
                    if (ltftKnown) " • LTFT ${String.format("%+.1f", state.ltftB1Percent)}%" else " • LTFT não informado pela ECU"
            }
        }

        if ((state.fuelLevelPercent ?: 100f) <= 12f) {
            alerts += VehicleHealthAlert(
                id = "low_fuel",
                severity = HealthSeverity.WARNING,
                subsystem = "Combustível",
                title = "Reserva de Combustível (${state.fuelLevelPercent?.toInt()}%)",
                detail = "Nível baixo no tanque pode aquecer a bomba de combustível submersa.",
                action = "Abasteça em breve."
            )
            penalty += 5
        }

        // 4. Emissões & DTCs
        val allDtcs = state.confirmedDtcs + state.pendingDtcs + state.permanentDtcs
        val hasCriticalDtc = allDtcs.any { it.severity == HealthSeverity.CRITICAL }
        var dtcStatus = HealthStatus.EXCELLENT
        val dtcSummary: String
        when {
            state.milOn || state.confirmedDtcs.isNotEmpty() -> {
                dtcStatus = if (hasCriticalDtc) HealthStatus.CRITICAL else HealthStatus.ATTENTION
                penalty += if (hasCriticalDtc) 32 else 20
                alerts += VehicleHealthAlert(
                    id = "mil_active",
                    severity = if (hasCriticalDtc) HealthSeverity.CRITICAL else HealthSeverity.WARNING,
                    subsystem = "Emissões & DTC",
                    title = if (state.milOn) "Luz de Injeção (Check Engine) ACESA" else "${state.confirmedDtcs.size} Falha(s) Confirmada(s)",
                    detail = state.confirmedDtcs.firstOrNull()?.let { "${it.code}: ${it.description}" }
                        ?: "A ECU registrou falha ativa na memória.",
                    action = "Acesse a aba Erros (DTC) para ver detalhes e recomendações."
                )
                dtcSummary = "${state.confirmedDtcs.size} confirmado(s) • ${state.pendingDtcs.size} pendente(s)"
            }
            state.pendingDtcs.isNotEmpty() -> {
                dtcStatus = HealthStatus.ATTENTION
                penalty += 8
                alerts += VehicleHealthAlert(
                    id = "pending_dtc",
                    severity = HealthSeverity.INFO,
                    subsystem = "Emissões & DTC",
                    title = "${state.pendingDtcs.size} Falha(s) Pendente(s) em Observação",
                    detail = state.pendingDtcs.first().let { "${it.code}: ${it.description}" },
                    action = "Se repetir no próximo ciclo de direção, acenderá a luz de injeção."
                )
                dtcSummary = "${state.pendingDtcs.size} pendente(s)"
            }
            else -> {
                dtcSummary = "0 falhas registradas"
            }
        }

        if ((state.catalystTempC ?: 0f) >= 920f) {
            penalty += 28
            alerts += VehicleHealthAlert(
                id = "cat_overheat",
                severity = HealthSeverity.CRITICAL,
                subsystem = "Emissões & Catalisador",
                title = "Catalisador Superaquecendo (${state.catalystTempC?.toInt()}°C)",
                detail = "Temperatura acima de 920°C indica combustível não queimado no escape (risco de derretimento).",
                action = "Evite acelerações fortes e verifique falhas de ignição (velas/bobinas)."
            )
        }

        if (state.fuelSystemHasFault) {
            penalty += 14
            alerts += VehicleHealthAlert(
                id = "fuel_sys_fault",
                severity = HealthSeverity.WARNING,
                subsystem = "Injeção & Mistura",
                title = "Falha na Malha de Combustível (PID 0103)",
                detail = "ECU reportou: ${state.fuelSystemStatusLabel}.",
                action = "Verifique sonda lambda, sensor MAF/MAP e código de falha na aba Erros."
            )
        }

        val warmIdle = state.coolantTempC >= 80 && state.speedKmh == 0 && state.throttlePercent <= 3 && state.rpm > 300
        if (warmIdle && state.rpm < 580) {
            penalty += 6
            alerts += VehicleHealthAlert(
                id = "idle_low",
                severity = HealthSeverity.WARNING,
                subsystem = "Marcha Lenta",
                title = "Marcha Lenta Baixa (${state.rpm} RPM)",
                detail = "O Fit 1.4 manual aquecido fica perto de 700 RPM. Abaixo de 600 o motor tende a vibrar e apagar.",
                action = "Limpar o corpo de borboleta e refazer o aprendizado de marcha lenta (motor ligado 10 min sem acelerar)."
            )
        } else if (warmIdle && state.rpm in 1051..1600) {
            alerts += VehicleHealthAlert(
                id = "idle_high",
                severity = HealthSeverity.INFO,
                subsystem = "Marcha Lenta",
                title = "Marcha Lenta Alta (${state.rpm} RPM)",
                detail = "Esperado ~700 RPM (até ~850 com A/C ligado). Lenta alta com motor quente sugere entrada falsa de ar ou aprendizado perdido após desligar a bateria.",
                action = "Verifique as mangueiras de vácuo/PCV e refaça o aprendizado de marcha lenta."
            )
        }
        val baro = state.barometricKpa ?: 101
        if (warmIdle && state.rpm in 600..1000 && (state.mapKpa ?: 0) > 45 && baro > 90) {
            alerts += VehicleHealthAlert(
                id = "idle_map_high",
                severity = HealthSeverity.INFO,
                subsystem = "Admissão / MAP",
                title = "Vácuo Fraco na Marcha Lenta (MAP ${state.mapKpa} kPa)",
                detail = "Um motor saudável em lenta fica em ~28–38 kPa. Valor alto indica entrada de ar, folga de válvula apertada ou sensor MAP descalibrado.",
                action = "Inspecione as mangueiras do coletor e a folga de válvulas na revisão de 40.000 km."
            )
        }

        // Misfires per cylinder (Mode 06): a single cylinder far above the others = coil/plug/injector.
        state.misfires?.takeIf { it.size >= 2 }?.let { cyls ->
            val counts = cyls.map { (it.currentCycle ?: 0).coerceAtLeast(it.average10Cycles ?: 0) }
            val worstIdx = counts.indices.maxByOrNull { counts[it] } ?: return@let
            val worst = counts[worstIdx]
            val others = counts.filterIndexed { i, _ -> i != worstIdx }
            val othersAvg = if (others.isEmpty()) 0.0 else others.average()
            if (worst >= 15 && worst >= othersAvg * 3 + 5) {
                val cyl = cyls[worstIdx].cylinder
                penalty += if (worst >= 60) 20 else 10
                alerts += VehicleHealthAlert(
                    id = "misfire_cyl_$cyl",
                    severity = if (worst >= 60) HealthSeverity.CRITICAL else HealthSeverity.WARNING,
                    subsystem = "Ignição / Combustão",
                    title = "Cilindro $cyl falhando ($worst falhas de combustão)",
                    detail = "A ECU está contando falhas só no cilindro $cyl (os outros: ${others.joinToString(" / ")}). Ainda não virou código P030$cyl, mas é o primeiro sinal.",
                    action = "Troque de lugar a bobina do cilindro $cyl com a de outro cilindro: se a falha mudar junto, é a bobina. Se não, verifique a vela e o bico."
                )
            } else if (counts.sum() >= 40) {
                penalty += 6
                alerts += VehicleHealthAlert(
                    id = "misfire_all",
                    severity = HealthSeverity.WARNING,
                    subsystem = "Ignição / Combustão",
                    title = "Falhas de combustão em vários cilindros (${counts.sum()})",
                    detail = "Falhas espalhadas apontam para causa comum: combustível ruim, velas gastas ou entrada de ar.",
                    action = "Verifique velas (troca a cada 60.000 km), combustível e mangueiras de vácuo."
                )
            }
        }

        // 5. Motor Geral
        val motorStatus = when {
            hasCriticalDtc || state.coolantTempC >= 112 -> HealthStatus.CRITICAL
            state.rpm > 5200 || state.engineLoadPercent > 90 -> HealthStatus.ATTENTION
            else -> HealthStatus.EXCELLENT
        }
        val motorSummary = "${state.rpm} RPM • Carga ${state.engineLoadPercent}% • Avanço ${String.format("%.1f", state.timingAdvanceDeg)}°"

        val finalScore = (100 - penalty).coerceIn(5, 100)
        val overallStatus = when {
            finalScore >= 88 && alerts.none { it.severity == HealthSeverity.CRITICAL } -> HealthStatus.EXCELLENT
            finalScore >= 70 && alerts.none { it.severity == HealthSeverity.CRITICAL } -> HealthStatus.GOOD
            finalScore >= 45 && alerts.none { it.severity == HealthSeverity.CRITICAL } -> HealthStatus.ATTENTION
            else -> HealthStatus.CRITICAL
        }

        return VehicleHealthReport(
            overallScore = finalScore,
            overallStatus = overallStatus,
            alerts = alerts.sortedBy { it.severity.ordinal },
            subsystems = listOf(
                SubsystemHealth("Motor & Combustão", motorStatus, motorSummary),
                SubsystemHealth("Arrefecimento", coolingStatus, coolantSummary),
                SubsystemHealth("Bateria & Alternador", electricalStatus, electricalSummary),
                SubsystemHealth("Injeção & Mistura", fuelStatus, fuelSummary),
                SubsystemHealth("Emissões & DTC", dtcStatus, dtcSummary)
            )
        )
    }
}
