# Compatibilidade

"Testado" significa que rodou naquele aparelho. "Deve funcionar (não testado)" vem só dos requisitos técnicos do código. O que não se sabe fica como "não verificado".

**Atenção:** os testes em central foram feitos com a versão do autor, que tem um player embutido. Esta versão pública compila e passa nos testes JVM, mas ainda não foi instalada em uma central.

## Aparelhos

| Marca / modelo | Plataforma / chip | Android | Tela | Status | De onde vem a informação |
|---|---|---|---|---|---|
| Central Topway T100 (firmware `T100_master.20251016`, interface DoFun/Eckom); marca comercial não verificada | Allwinner A133, ARM 32 bits, 2 GB | 10 (API 29) | 1280x720, 160 dpi | **Testado** | Propriedades lidas do aparelho e instalações feitas nele; a última em 06/12/2026 |
| Outras centrais Topway com `android.tw.john.TWUtil` | não verificado | 7.0 ou mais novo | não verificado | Deve funcionar (não testado) | O código acessa a classe por reflexão; `minSdk 24` |
| Centrais Android sem Topway, com `armeabi-v7a` | não verificado | 7.0 ou mais novo | paisagem | Deve funcionar (não testado), sem os recursos Topway | O código desativa a ponte Topway quando ela não existe |
| Aparelhos somente `arm64-v8a` | não verificado | não verificado | não verificado | não verificado | O build padrão inclui `armeabi-v7a` e `x86_64` |
| Emulador Android x86_64 | emulador | não verificado | 1280x720 | Testado só em emulador (não é central) | Testes durante o desenvolvimento |
| Qualquer aparelho com Android abaixo de 7.0 | | < 7.0 | | Não instala | `minSdk 24` |

## Recursos na central testada

| Recurso | Situação |
|---|---|
| Instalar e abrir a versão do autor, como launcher padrão | Testado (06/12/2026, sem travamento) |
| Rádio FM nativo com RDS | Testado em versão anterior (28/11/2026); não retestado na atual |
| Bluetooth: atender, recusar, discar, música | Testado em versão anterior (28/11/2026) |
| OBD2 ELM327 Bluetooth LE | Testado no carro em versão anterior |
| OBD2 ELM327 Wi-Fi | Só com simulador |
| Retomar rádio ao ligar | Testado em versão anterior |
| Música: controlar o player ativo | Não testado na central (mudou nesta versão pública) |
| Equalização (PT2313) | não verificado |
| Entrada AUX | Não testada |
| Pen drive | Não testado na central |

O código reconhece também os chips de áudio ROHM, AK7602, AK7604, SI47925 e ASP3702. **Nenhum deles foi testado.**

## Vendor: o que o app procura em uma Topway

`android.tw.john.TWUtil` (rádio, sinais, áudio), `com.tw.bt` e `com.tw.service.xt` (Bluetooth), `com.tw.eq` (referência do protocolo de áudio) e `/sys/class/twctrl/` (farol).

Testou em outra central? Abra uma issue com modelo, chip, versão do Android, resolução e o que funcionou. Não envie IP, número de série, placa, chassi ou logs sem revisar.
