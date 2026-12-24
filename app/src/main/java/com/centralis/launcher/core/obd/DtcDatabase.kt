package com.centralis.launcher.core.obd

enum class DtcCategory(val label: String) {
    CONFIRMED("Confirmado (Modo 03)"),
    PENDING("Pendente (Modo 07)"),
    PERMANENT("Permanente (Modo 0A)")
}

enum class HealthSeverity(val label: String) {
    CRITICAL("CRÍTICO"),
    WARNING("ATENÇÃO"),
    INFO("INFO")
}

data class DtcCode(
    val code: String,
    val category: DtcCategory,
    val subsystem: String,
    val severity: HealthSeverity,
    val description: String,
    val recommendation: String
)

private data class DtcTemplate(
    val subsystem: String,
    val severity: HealthSeverity,
    val description: String,
    val recommendation: String
)

/**
 * Comprehensive Portuguese SAE J2012 DTC dictionary covering Powertrain (P0/P2),
 * Chassis (C0), Body (B0), and CAN Network (U0) faults with actionable diagnostics.
 */
object DtcDatabase {

    private val ENTRIES: Map<String, DtcTemplate> = mapOf(
        // Ar & Combustível
        "P0100" to DtcTemplate("Admissão / MAF", HealthSeverity.WARNING, "Falha no circuito do sensor de fluxo de massa de ar (MAF)", "Limpar sensor MAF com limpa-contatos apropriado e verificar chicote."),
        "P0101" to DtcTemplate("Admissão / MAF", HealthSeverity.WARNING, "Faixa/desempenho fora do padrão no sensor MAF", "Verificar vazamentos pós-filtro de ar e sujeira no filamento do MAF."),
        "P0105" to DtcTemplate("Admissão / MAP", HealthSeverity.WARNING, "Falha no circuito do sensor de pressão do coletor (MAP)", "Conferir mangueira de vácuo, conector e vedação do coletor."),
        "P0106" to DtcTemplate("Admissão / MAP", HealthSeverity.WARNING, "Faixa/desempenho incorreto no sensor MAP / Barométrico", "Checar entrada falsa de ar ou sensor MAP obstruído."),
        "P0107" to DtcTemplate("Admissão / MAP", HealthSeverity.WARNING, "Sinal baixo no sensor MAP", "Verificar curto para massa ou fio rompido no chicote do MAP."),
        "P0110" to DtcTemplate("Admissão / IAT", HealthSeverity.INFO, "Falha no sensor de temperatura do ar admitido (IAT)", "Inspecionar conector do sensor IAT (muitas vezes integrado ao MAF/MAP)."),
        "P0115" to DtcTemplate("Arrefecimento", HealthSeverity.CRITICAL, "Falha no circuito do sensor de temperatura do motor (ECT)", "Partida difícil e ventoinha ligada direto. O sensor ECT fica na carcaça da termostática; testar sensor e conector."),
        "P0116" to DtcTemplate("Arrefecimento", HealthSeverity.WARNING, "Desempenho/faixa incorreta do sensor de temperatura ECT", "Verificar válvula termostática travada aberta ou sensor lento."),
        "P0117" to DtcTemplate("Arrefecimento", HealthSeverity.CRITICAL, "Sinal baixo (alta temperatura / curto) no sensor ECT", "Verificar nível de líquido, curto no chicote e risco de superaquecimento."),
        "P0118" to DtcTemplate("Arrefecimento", HealthSeverity.CRITICAL, "Sinal alto (circuito aberto) no sensor ECT", "Checar conector desconectado ou fio quebrado no sensor de temperatura."),
        "P0120" to DtcTemplate("Aceleração / TPS", HealthSeverity.CRITICAL, "Falha no sensor de posição da borboleta (TPS A)", "Limpar corpo de borboleta (TBI) e verificar chicote do acelerador."),
        "P0121" to DtcTemplate("Aceleração / TPS", HealthSeverity.WARNING, "Sinal incoerente no sensor de posição da borboleta (TPS)", "Reaprender ponto zero do TBI ou testar pistas do potenciômetro."),
        "P0128" to DtcTemplate("Arrefecimento", HealthSeverity.WARNING, "Temperatura abaixo da faixa ideal (termostática travada aberta)", "Motor demora a aquecer e consome mais. Avaliar troca da válvula termostática."),

        // Sonda Lambda / Mistura
        "P0130" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Falha no circuito da Sonda Lambda (Banco 1 Sensor 1)", "Verificar conector da sonda pré-catalisador e fusível de aquecimento."),
        "P0131" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Tensão baixa na Sonda Lambda B1S1 (mistura pobre persistente)", "Checar entrada de ar falso no escapamento, pressão de combustível e bicos."),
        "P0132" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Tensão alta na Sonda Lambda B1S1 (mistura rica / curto)", "Checar bicos gotejando, regulador de pressão ou sonda contaminada."),
        "P0133" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Resposta lenta da Sonda Lambda (Banco 1 Sensor 1)", "Sonda envelhecida pode elevar o consumo em até 15%. Avaliar substituição."),
        "P0134" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Sem atividade detectada na Sonda Lambda B1S1", "Verificar alimentação 12V do aquecedor da sonda e chicote próximo ao escape."),
        "P0135" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Falha no aquecedor da Sonda Lambda (Banco 1 Sensor 1)", "Medir resistência do aquecedor da sonda e verificar fusível da injeção."),
        "P0136" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Falha no circuito da Sonda Pós-Catalisador (B1S2)", "Inspecionar sonda traseira e fiação sob o assoalho."),
        "P0141" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Falha no aquecedor da Sonda Pós-Catalisador (B1S2)", "Testar resistência da sonda traseira e alimentação 12V."),
        "P0171" to DtcTemplate("Injeção & Mistura", HealthSeverity.WARNING, "Sistema com mistura muito POBRE (Banco 1)", "Procurar entrada falsa de ar, filtro/bomba de combustível fraca ou bicos sujos."),
        "P0172" to DtcTemplate("Injeção & Mistura", HealthSeverity.WARNING, "Sistema com mistura muito RICA (Banco 1)", "Checar pressão alta de combustível, sensor MAF/MAP, bico travado aberto ou etanol/gasolina adulterada."),
        "P0174" to DtcTemplate("Injeção & Mistura", HealthSeverity.WARNING, "Sistema com mistura muito POBRE (Banco 2)", "Verificar entradas de vácuo, MAF e pressão da linha de combustível."),
        "P0175" to DtcTemplate("Injeção & Mistura", HealthSeverity.WARNING, "Sistema com mistura muito RICA (Banco 2)", "Verificar bicos injetores, regulador de pressão e sensor MAF."),

        // Bicos Injetores
        "P0200" to DtcTemplate("Injeção", HealthSeverity.CRITICAL, "Falha no circuito dos bicos injetores", "Inspecionar alimentação 12V dos bicos e relé principal da injeção."),
        "P0201" to DtcTemplate("Injeção", HealthSeverity.CRITICAL, "Falha no circuito do injetor Cilindro 1", "Testar resistência da bobina do bico 1 e pulso do módulo."),
        "P0202" to DtcTemplate("Injeção", HealthSeverity.CRITICAL, "Falha no circuito do injetor Cilindro 2", "Testar resistência da bobina do bico 2 e conector."),
        "P0203" to DtcTemplate("Injeção", HealthSeverity.CRITICAL, "Falha no circuito do injetor Cilindro 3", "Testar resistência da bobina do bico 3 e conector."),
        "P0204" to DtcTemplate("Injeção", HealthSeverity.CRITICAL, "Falha no circuito do injetor Cilindro 4", "Testar resistência da bobina do bico 4 e conector."),
        "P0217" to DtcTemplate("Arrefecimento", HealthSeverity.CRITICAL, "Condição de SUPERAQUECIMENTO do motor registrada", "Pare o veículo com segurança! Verificar nível de água, ventoinha e vazamentos."),
        "P0230" to DtcTemplate("Combustível", HealthSeverity.CRITICAL, "Falha no circuito primário da bomba de combustível", "Verificar relé, fusível e conector da bomba de combustível."),

        // Ignição / Misfire
        "P0300" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição (Misfire) aleatória / múltipla nos cilindros", "Risco ao catalisador! Conferir velas, cabos, bobinas, bicos e qualidade do combustível."),
        "P0301" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 1", "Inspecionar vela, cabo/bobina e bico injetor do cilindro 1."),
        "P0302" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 2", "Inspecionar vela, cabo/bobina e bico injetor do cilindro 2."),
        "P0303" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 3", "Inspecionar vela, cabo/bobina e bico injetor do cilindro 3."),
        "P0304" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 4", "Inspecionar vela, cabo/bobina e bico injetor do cilindro 4."),
        "P0305" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 5", "Inspecionar vela, bobina e bico do cilindro 5."),
        "P0306" to DtcTemplate("Ignição / Combustão", HealthSeverity.CRITICAL, "Falha de ignição detectada no Cilindro 6", "Inspecionar vela, bobina e bico do cilindro 6."),
        "P0325" to DtcTemplate("Ignição", HealthSeverity.WARNING, "Falha no sensor de detonação (Knock Sensor 1)", "Motor pode atrasar ponto e perder força. Checar torque e chicote do sensor."),
        "P0335" to DtcTemplate("Sensores Motor", HealthSeverity.CRITICAL, "Falha no sensor de rotação do virabrequim (CKP)", "Pode causar apagamento súbito ou não pegar. Inspecionar roda fônica e sensor CKP."),
        "P0340" to DtcTemplate("Sensores Motor", HealthSeverity.CRITICAL, "Falha no sensor de fase do comando de válvulas (CMP)", "Verificar sensor CMP, chicote e o sincronismo da corrente de comando (o motor L13 usa corrente, não correia)."),
        "P0351" to DtcTemplate("Ignição", HealthSeverity.CRITICAL, "Falha no circuito primário/secundário da Bobina A", "Testar bobina de ignição e sinal de disparo da ECU."),
        "P0352" to DtcTemplate("Ignição", HealthSeverity.CRITICAL, "Falha no circuito primário/secundário da Bobina B", "Testar bobina de ignição e chicote."),

        // Emissões / Catalisador / EGR / EVAP
        "P0401" to DtcTemplate("Emissões / EGR", HealthSeverity.WARNING, "Fluxo insuficiente na válvula EGR", "Limpar dutos de carbonização e testar atuação da válvula EGR."),
        "P0420" to DtcTemplate("Emissões / Catalisador", HealthSeverity.WARNING, "Eficiência do catalisador abaixo do limite (Banco 1)", "Verificar vazamentos no escape, sonda traseira ou desgaste interno do catalisador."),
        "P0430" to DtcTemplate("Emissões / Catalisador", HealthSeverity.WARNING, "Eficiência do catalisador abaixo do limite (Banco 2)", "Verificar sonda pós-catalisador B2 e integridade do catalisador."),
        "P0441" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Fluxo de purga incorreto no sistema EVAP (cânister)", "Testar válvula solenóide de purga do cânister."),
        "P0442" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Pequeno vazamento detectado no sistema EVAP", "Verificar se a tampa do tanque de combustível está bem fechada e vedada."),
        "P0443" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Falha elétrica na válvula de purga do cânister", "Verificar conector e resistência da válvula de purga."),
        "P0455" to DtcTemplate("Emissões / EVAP", HealthSeverity.WARNING, "Grande vazamento no sistema EVAP / tampa do tanque solta", "Conferir fechamento da tampa do tanque e mangueiras do cânister."),
        "P0480" to DtcTemplate("Arrefecimento", HealthSeverity.CRITICAL, "Falha no circuito de controle da Ventoinha 1 (Relé)", "Risco de superaquecimento no trânsito! Verificar relé, fusível e resistência da ventoinha."),

        // Marcha Lenta / Velocidade / Elétrica
        "P0500" to DtcTemplate("Velocidade / ABS", HealthSeverity.WARNING, "Falha no sensor de velocidade do veículo (VSS)", "Velocímetro e hodômetro do Centralis param de contar pela ECU. Checar o sensor de velocidade (VSS) no câmbio e o chicote."),
        "P0505" to DtcTemplate("Marcha Lenta", HealthSeverity.WARNING, "Falha no sistema de controle da marcha lenta (IAC)", "Limpar corpo de borboleta e atuador de marcha lenta."),
        "P0506" to DtcTemplate("Marcha Lenta", HealthSeverity.INFO, "Rotação de marcha lenta abaixo do esperado", "TBI sujo ou entrada de ar obstruída. Realizar limpeza de borboleta."),
        "P0507" to DtcTemplate("Marcha Lenta", HealthSeverity.INFO, "Rotação de marcha lenta acima do esperado", "Procurar entrada falsa de ar no coletor ou refazer o aprendizado de marcha lenta (comum no Fit após desligar a bateria: ignição ligada, partida e lenta sem acelerar até a ventoinha ligar)."),
        "P0563" to DtcTemplate("Elétrica / Alternador", HealthSeverity.CRITICAL, "Tensão do sistema elétrico ALTA (sobrecarga)", "Regulador de voltagem do alternador pode estar em curto (>15V). Risco aos módulos."),

        // Módulo & Transmissão
        "P0600" to DtcTemplate("Módulo ECU", HealthSeverity.CRITICAL, "Falha na comunicação serial da ECU", "Verificar alimentação, aterramentos e barramento CAN."),
        "P0700" to DtcTemplate("Transmissão", HealthSeverity.CRITICAL, "Solicitação de luz de falha pelo Módulo do Câmbio (TCM)", "Escanear módulo de transmissão; verificar nível/estado do fluido ATF."),
        "P0715" to DtcTemplate("Transmissão", HealthSeverity.WARNING, "Falha no sensor de rotação de entrada da transmissão", "Verificar sensor da caixa e nível de fluido."),
        "P0720" to DtcTemplate("Transmissão", HealthSeverity.WARNING, "Falha no sensor de rotação de saída da transmissão", "Inspecionar sensor de saída do câmbio."),
        "P0741" to DtcTemplate("Transmissão", HealthSeverity.WARNING, "Desempenho / travamento da embreagem do conversor (TCC)", "Troca de óleo ATF e inspeção de solenóide TCC recomendadas."),

        // Pressão Combustível Direta / Turbo (Carros Modernos Flex/TSI/Turbo)
        "P0011" to DtcTemplate("Comando Variável (VVT)", HealthSeverity.WARNING, "Avanço excessivo no comando de admissão (VVT)", "Verificar nível e viscosidade do óleo do motor e solenóide VVT."),
        "P0016" to DtcTemplate("Sincronismo Motor", HealthSeverity.CRITICAL, "Correlação incorreta Virabrequim / Comando (CKP/CMP)", "Verificar o sincronismo da corrente de comando (L13 usa corrente) e o tensor imediatamente."),
        "P0087" to DtcTemplate("Combustível Alta Pressão", HealthSeverity.CRITICAL, "Pressão na linha de combustível muito BAIXA", "Verificar bomba de alta/baixa pressão e filtro de combustível."),
        "P0299" to DtcTemplate("Turbo / Sobrealimentação", HealthSeverity.WARNING, "Pressão do turbocompressor abaixo do especificado", "Checar mangueiras do intercooler rasgadas, válvula diverter ou wastegate."),

        // Rede CAN & Chassis
        "U0100" to DtcTemplate("Rede CAN", HealthSeverity.CRITICAL, "Perda de comunicação com o módulo do motor (ECM/PCM)", "Verificar alimentação da ECU, fusíveis e linhas CAN-H/CAN-L."),
        "U0101" to DtcTemplate("Rede CAN", HealthSeverity.CRITICAL, "Perda de comunicação com o módulo de transmissão (TCM)", "Inspecionar conector do câmbio e barramento CAN."),
        "U0121" to DtcTemplate("Rede CAN / ABS", HealthSeverity.WARNING, "Perda de comunicação com o módulo ABS", "Verificar alimentação e fusíveis da unidade hidráulica ABS."),
        "C0035" to DtcTemplate("Freios / ABS", HealthSeverity.WARNING, "Falha no sensor de velocidade da roda dianteira esquerda", "Limpar sensor ABS da roda DE e inspecionar chicote."),
        "C0040" to DtcTemplate("Freios / ABS", HealthSeverity.WARNING, "Falha no sensor de velocidade da roda dianteira direita", "Limpar sensor ABS da roda DD e inspecionar chicote."),

        // Específicos Honda Fit 2013 1.4 LX (L13 i-VTEC SOHC flex, câmbio manual 5 marchas, ECM em 7E8)
        "P2646" to DtcTemplate("i-VTEC (Honda)", HealthSeverity.CRITICAL, "Interruptor de pressão de óleo do balancim VTEC: desempenho / travado desligado", "Primeiro confira nível e estado do óleo (Honda 10W-30, 3,6 L): óleo baixo ou vencido é a causa nº 1. Depois limpe a tela do solenoide VTEC e teste o interruptor de pressão."),
        "P2647" to DtcTemplate("i-VTEC (Honda)", HealthSeverity.WARNING, "Interruptor de pressão de óleo do balancim VTEC travado ligado", "Solenoide VTEC preso aberto ou interruptor em curto. Verificar chicote e tela do solenoide."),
        "P2648" to DtcTemplate("i-VTEC (Honda)", HealthSeverity.WARNING, "Circuito do solenoide de controle de óleo do VTEC: sinal baixo", "Medir resistência do solenoide VTEC (~14–30 Ω) e o conector no cabeçote."),
        "P2649" to DtcTemplate("i-VTEC (Honda)", HealthSeverity.WARNING, "Circuito do solenoide de controle de óleo do VTEC: sinal alto", "Fio do solenoide VTEC aberto ou conector solto/oxidado."),
        "P1259" to DtcTemplate("i-VTEC (Honda)", HealthSeverity.WARNING, "Falha no sistema VTEC (Honda)", "Mesmo roteiro do P2646: nível de óleo, tela do solenoide e interruptor de pressão."),
        "P1456" to DtcTemplate("Emissões / EVAP (Honda)", HealthSeverity.INFO, "Vazamento EVAP no lado do tanque de combustível (Honda)", "Na maioria das vezes é a tampa do tanque: aperte até dar os cliques ou troque a vedação. O código apaga sozinho após alguns ciclos."),
        "P1457" to DtcTemplate("Emissões / EVAP (Honda)", HealthSeverity.INFO, "Vazamento EVAP no lado do cânister (Honda)", "Válvula de corte do respiro do cânister (CVS) emperrada ou mangueiras do cânister rachadas, sob o assoalho traseiro."),
        "P1297" to DtcTemplate("Elétrica / ELD (Honda)", HealthSeverity.WARNING, "Detector de carga elétrica (ELD): sinal baixo", "O ELD fica na caixa de fusíveis do motor e comanda a carga econômica do alternador. Verificar a caixa de fusíveis e o chicote."),
        "P1298" to DtcTemplate("Elétrica / ELD (Honda)", HealthSeverity.WARNING, "Detector de carga elétrica (ELD): sinal alto", "Circuito do ELD aberto. Sem ele o alternador perde o controle de carga e a lenta pode oscilar com faróis/A/C."),
        "P1607" to DtcTemplate("Módulo ECU (Honda)", HealthSeverity.CRITICAL, "Falha interna do ECM/PCM (Honda)", "Apague e observe. Se voltar, verificar alimentação e massas do ECM antes de condenar o módulo."),
        "P0497" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Fluxo de purga do EVAP baixo", "Válvula de purga do cânister travada fechada ou mangueira entupida."),
        "P0496" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Fluxo de purga do EVAP alto (sem comando)", "Válvula de purga travada aberta: costuma causar marcha lenta irregular logo após abastecer."),
        "P0456" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Vazamento muito pequeno no sistema EVAP", "Tampa do tanque e mangueiras do cânister."),
        "P0451" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Sensor de pressão do tanque (FTP): desempenho", "Sensor FTP fica junto ao cânister. Verificar conector e mangueira."),
        "P0498" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Válvula de respiro do cânister: sinal baixo", "Testar a válvula CVS e o chicote sob o carro."),
        "P0499" to DtcTemplate("Emissões / EVAP", HealthSeverity.INFO, "Válvula de respiro do cânister: sinal alto", "Fio aberto ou válvula CVS queimada."),
        "P2101" to DtcTemplate("Corpo de Borboleta (Honda DBW)", HealthSeverity.CRITICAL, "Falha no motor/atuador da borboleta eletrônica", "O Fit entra em modo de emergência (lenta alta, sem aceleração). Verificar conector do corpo de borboleta e sujeira travando a borboleta."),
        "P2118" to DtcTemplate("Corpo de Borboleta (Honda DBW)", HealthSeverity.CRITICAL, "Corrente do atuador da borboleta eletrônica fora da faixa", "Limpar e testar o corpo de borboleta; checar o relé do atuador."),
        "P2135" to DtcTemplate("Corpo de Borboleta (Honda DBW)", HealthSeverity.CRITICAL, "Correlação incorreta entre os sensores A/B de posição da borboleta", "Conector do corpo de borboleta oxidado ou pista do sensor gasta."),
        "P2176" to DtcTemplate("Corpo de Borboleta (Honda DBW)", HealthSeverity.WARNING, "Aprendizado da posição mínima da borboleta não concluído", "Comum após limpeza ou troca de bateria: ligar a ignição sem acelerar, dar a partida e deixar em lenta até a ventoinha ligar."),
        "P2138" to DtcTemplate("Pedal do Acelerador (Honda DBW)", HealthSeverity.CRITICAL, "Correlação incorreta nos sensores A/B do pedal do acelerador", "Verificar o conector do sensor no pedal e o chicote sob o painel."),
        "P2195" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Sonda dianteira travada indicando mistura pobre", "Entrada falsa de ar no escape antes da sonda ou sonda contaminada."),
        "P2196" to DtcTemplate("Sonda Lambda", HealthSeverity.WARNING, "Sonda dianteira travada indicando mistura rica", "Sonda contaminada, bico gotejando ou pressão de combustível alta."),
        "P2270" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Sonda traseira (pós-catalisador) travada pobre", "Furo no escapamento perto da sonda traseira ou sonda envelhecida."),
        "P2271" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Sonda traseira (pós-catalisador) travada rica", "Sonda traseira contaminada ou mistura rica persistente."),
        "P0137" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Sonda traseira B1S2: tensão baixa", "Vazamento no escapamento ou sonda traseira fraca."),
        "P0138" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Sonda traseira B1S2: tensão alta", "Sonda traseira em curto ou mistura rica."),
        "P0139" to DtcTemplate("Sonda Lambda", HealthSeverity.INFO, "Sonda traseira B1S2: resposta lenta", "Sonda envelhecida; costuma vir junto com o P0420."),
        "P0108" to DtcTemplate("Admissão / MAP", HealthSeverity.WARNING, "Sinal alto no sensor MAP", "Conector do MAP solto (fica no coletor de admissão) ou fio de referência de 5 V aberto."),
        "P0112" to DtcTemplate("Admissão / IAT", HealthSeverity.INFO, "Sensor de temperatura do ar admitido: sinal baixo", "Sensor IAT em curto; verificar o conector na caixa do filtro/duto."),
        "P0113" to DtcTemplate("Admissão / IAT", HealthSeverity.INFO, "Sensor de temperatura do ar admitido: sinal alto", "Conector do IAT solto, muito comum após trocar o filtro de ar."),
        "P0122" to DtcTemplate("Aceleração / TPS", HealthSeverity.CRITICAL, "Sensor de posição da borboleta: sinal baixo", "Verificar o conector do corpo de borboleta eletrônico."),
        "P0123" to DtcTemplate("Aceleração / TPS", HealthSeverity.CRITICAL, "Sensor de posição da borboleta: sinal alto", "Verificar o conector do corpo de borboleta eletrônico."),
        "P0326" to DtcTemplate("Ignição", HealthSeverity.WARNING, "Sensor de detonação: desempenho", "Gasolina de baixa qualidade ou sensor solto. Abasteça em posto confiável e confira o torque do sensor."),
        "P0327" to DtcTemplate("Ignição", HealthSeverity.WARNING, "Sensor de detonação: sinal baixo", "Conector do sensor de detonação (sob o coletor) oxidado ou fio rompido."),
        "P0328" to DtcTemplate("Ignição", HealthSeverity.WARNING, "Sensor de detonação: sinal alto", "Chicote do sensor de detonação em curto."),
        "P0339" to DtcTemplate("Sensores Motor", HealthSeverity.CRITICAL, "Sensor de rotação (CKP): sinal intermitente", "Pode apagar o motor em movimento. Verificar o conector do CKP e a folga do sensor."),
        "P0344" to DtcTemplate("Sensores Motor", HealthSeverity.CRITICAL, "Sensor de fase (CMP): sinal intermitente", "Verificar o conector do sensor de fase no cabeçote."),
        "P0606" to DtcTemplate("Módulo ECU", HealthSeverity.CRITICAL, "Falha no processador do ECM", "Verificar alimentação e massas; se persistir, diagnóstico de módulo."),
        "P0562" to DtcTemplate("Elétrica / Bateria", HealthSeverity.CRITICAL, "Tensão do sistema elétrico BAIXA", "Testar bateria, alternador, correia de acessórios e cabos de massa. Lembre que no Honda a tensão de 12,5–13 V em cruzeiro é normal (ELD)."),
        "P0847" to DtcTemplate("Transmissão automática", HealthSeverity.INFO, "Interruptor de pressão da 2ª embreagem (só câmbio automático)", "Este Fit é manual: um código de câmbio automático indica leitura de outro módulo ou ECU trocada. Confira a ECU."),
    )

    fun resolve(code: String, category: DtcCategory): DtcCode {
        val norm = code.uppercase().trim()
        val known = ENTRIES[norm]
        if (known != null) {
            return DtcCode(
                code = norm,
                category = category,
                subsystem = known.subsystem,
                severity = known.severity,
                description = known.description,
                recommendation = known.recommendation
            )
        }

        // Smart SAE J2012 structural decoder for unknown OEM/extended codes
        val subsystem = when {
            norm.startsWith("P01") || norm.startsWith("P02") -> "Injeção & Ar/Combustível"
            norm.startsWith("P03") -> "Ignição / Combustão"
            norm.startsWith("P04") -> "Emissões & Catalisador"
            norm.startsWith("P05") -> "Marcha Lenta & Velocidade"
            norm.startsWith("P06") -> "Módulo ECU & Memória"
            norm.startsWith("P07") || norm.startsWith("P08") -> "Transmissão / Câmbio"
            // SAE J2012: P1xxx e P30xx-P33xx = montadora; P2xxx = genérico SAE
            norm.startsWith("P1") || norm.startsWith("P3") -> "Powertrain Específico Montadora"
            norm.startsWith("P2") -> "Powertrain (genérico SAE)"
            norm.startsWith("C") -> "Chassis / Freios ABS / Direção"
            norm.startsWith("B") -> "Carroceria / Conforto / Airbag"
            norm.startsWith("U") -> "Rede de Comunicação CAN"
            else -> "Diagnóstico Automotivo"
        }

        val severity = when {
            norm.startsWith("P03") || norm.startsWith("U01") || norm.startsWith("P07") -> HealthSeverity.CRITICAL
            category == DtcCategory.PENDING -> HealthSeverity.INFO
            else -> HealthSeverity.WARNING
        }

        return DtcCode(
            code = norm,
            category = category,
            subsystem = subsystem,
            severity = severity,
            description = "Código $norm detectado em $subsystem",
            recommendation = "Consulte o manual técnico da montadora para o código $norm ou monitore os sensores ao vivo."
        )
    }
}
