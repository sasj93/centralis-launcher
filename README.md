# Centralis

Launcher Android para central multimídia de carro. Em vez de uma grade de ícones, a tela inicial é um painel de bordo com música, rádio, telefone, dados do carro pelo OBD2 e os seus aplicativos.

Pacote: `com.centralis.launcher` · Versão: 1.0.0 · Android 7.0 ou mais novo · Interface em português.

**Código disponível para uso não comercial** (veja [Licença](#licença)).

> Projeto independente. Não é afiliado, patrocinado nem aprovado por nenhum fabricante de carro, de central multimídia ou de aplicativo citado aqui. Os nomes aparecem só para descrever compatibilidade.

## Segurança ao volante

Configure e instale com o carro parado. Não opere a tela, não mexa em ajustes e não assista a vídeos dirigindo. O app não dá avisos de velocidade, de freio de mão ou de bateria por som, e os valores mostrados (velocidade, consumo, diagnóstico) não substituem o painel do carro nem um mecânico. Respeite a legislação de trânsito.

## O que ele faz

| Área | Recursos |
|---|---|
| Cockpit | Velocímetro, conta-giros (com scanner) ou bússola (só GPS), computador de viagem, média de consumo, mídia tocando, botão de navegação |
| Música | Mostra e controla o player que estiver tocando (pelo acesso a notificações) ou abre o aplicativo de música que você escolher |
| Rádio | Tuner FM/AM nativo em centrais Topway (presets, RDS, busca) e web rádio |
| Telefone | Chamadas pelo Bluetooth de fábrica da Topway |
| Vídeos e Apps | Abre os aplicativos que você escolher, em janela (freeform) ou em tela cheia com uma barra da Centralis |
| Veículo | ELM327 por Wi-Fi ou Bluetooth LE: sensores, códigos de falha, consumo, abastecimentos, hodômetro e plano de manutenção |
| Outros | Gerenciador de arquivos e pen drive, entrada AUX, tema dia/noite, relógio que funciona sem internet, teclas do volante, retomada do rádio ao ligar |

A versão que o autor usa tem um player de música embutido que não está incluído aqui.

Algumas partes foram feitas para um conjunto específico e precisam ser adaptadas em outros:

- O plano de manutenção e a estimativa de marcha vêm de um **perfil de exemplo**: Honda Fit 2013 1.4 manual.
- As estações de rádio e as coordenadas iniciais são **exemplos**. Edite [`OwnerDefaults.kt`](app/src/main/java/com/centralis/launcher/core/OwnerDefaults.kt) antes de compilar. Os presets também podem ser salvos e renomeados na tela do rádio, e nomes recebidos por RDS têm prioridade.
- O código não traz câmera de ré própria, mapa offline, assistente de voz nem alertas de radar. A câmera de ré é a da própria central, e a navegação é o aplicativo que você escolher em **Ajustes**.
- A imagem do carro no cockpit **não está neste repositório** (o modelo 3D de origem não tem licença de redistribuição confirmada). Sem ela, esse espaço fica sem o desenho.

## Compatibilidade

Os testes em aparelho foram feitos em **uma** central, Topway T100 (Allwinner A133, Android 10, 1280x720), com a versão do autor; esta versão pública ainda não foi instalada nela. Detalhes, evidências e o que funciona fora dela em [docs/COMPATIBILIDADE.md](docs/COMPATIBILIDADE.md).

## Requisitos

- Android 7.0 (API 24) ou mais novo, ARM 32 bits (`armeabi-v7a`). Tela em paisagem; o layout foi desenhado para 1280x720.
- Um computador com Android Studio (JDK 17 ou mais novo e Android SDK 36) para compilar. **Não há APK pronto para baixar.**
- Acesso ADB à central (ou um jeito de instalar APK de fora da loja).
- Opcional: scanner ELM327 (Wi-Fi ou Bluetooth LE).

## Instalação passo a passo

1. Anote qual é o launcher atual da central, para poder voltar:
   ```bash
   adb shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME
   ```
2. Compile o APK (seção [Como compilar](#como-compilar)).
3. Ative na central as opções de desenvolvedor e a depuração ADB. O caminho varia conforme o fabricante.
4. Conecte, com o computador na mesma rede (ou por cabo USB):
   ```bash
   adb connect IP_DA_CENTRAL:PORTA
   ```
   Aceite o aviso de autorização na tela da central.
5. Instale:
   ```bash
   adb install -r app/build/outputs/apk/car/app-car.apk
   ```
6. Recomendado em aparelhos fracos, para as listas rolarem sem engasgar (leva alguns minutos):
   ```bash
   adb shell cmd package compile -m speed -f com.centralis.launcher
   ```
7. Abra a Centralis, conceda as permissões pedidas e revise a tela **Ajustes**.

Para os aplicativos abrirem em janela dentro da área de trabalho (opcional):

```bash
adb shell settings put global enable_freeform_support 1
```

Desligue a depuração ADB quando terminar. ADB por rede aberto permite que qualquer pessoa na mesma rede controle a central.

## Definir como launcher padrão

- No app: **Ajustes → Definir Centralis como Launcher Padrão**; ou
- aperte o botão Início e escolha **Centralis → Sempre**; ou
- pelo computador:
  ```bash
  adb shell cmd package set-home-activity com.centralis.launcher/.MainActivity
  ```

## Voltar ao launcher original

- Nas configurações do Android: **Apps → Apps padrão → App de início** e escolha o launcher de fábrica; ou
- pelo computador, com o nome que você anotou no passo 1:
  ```bash
  adb shell cmd package set-home-activity PACOTE/ATIVIDADE
  ```

Para desinstalar: se ativou o **Administrador do dispositivo**, desative antes (Configurações → Segurança). Depois rode `adb uninstall com.centralis.launcher`. Se alterou o freeform: `adb shell settings put global enable_freeform_support 0`.

## Permissões

| Permissão | Para quê |
|---|---|
| Localização (precisa e aproximada) | Velocidade por GPS, bússola, hodômetro sem scanner, dia/noite pelo sol; exigida para Bluetooth LE em Android antigo |
| Internet, estado da rede e do Wi-Fi, alterar rede | Web rádio, scanner Wi-Fi |
| Bluetooth (conectar, procurar, administrar) | Scanner OBD2 Bluetooth LE |
| Armazenamento e mídia (leitura e escrita) | Gerenciador de arquivos e pen drive |
| Sobrepor a outros apps | Barra da Centralis sobre aplicativos externos |
| Listar todos os aplicativos | Tela de Apps e escolha dos aplicativos embutidos |
| Acesso a notificações (você ativa) | Capa, nome da música e controles de outros players |
| Administrador do dispositivo (opcional) | Apenas bloquear a tela |
| Alterar configurações do sistema (opcional) | Brilho, modo de tela e rotação |
| Estatísticas de uso (opcional) | Gerenciar apps abertos e memória |
| Ignorar otimização de bateria (opcional) | Evitar que o Android encerre OBD, GPS ou a barra |
| Notificações e serviços em primeiro plano | Barra da Centralis funcionando sobre outros apps |
| Ajustar áudio | Volume e equalização |
| Executar comando no Termux (`RUN_COMMAND`) | Ponte SSH opcional, explicada abaixo |

### Ponte SSH com o Termux (leia antes de usar o Termux)

A opção "Manter Ponte SSH Ativa ao Iniciar" vem **desligada**. Se você ligar e o **Termux** estiver instalado, a Centralis tenta iniciar o servidor `sshd` (porta 8022) e manter o aparelho acordado. Nenhuma chave SSH vem no código: só é autorizada a chave que você colocar em **Ajustes** ou em `local.properties` na hora de compilar.

Com essa mesma opção ligada, se o aplicativo **Tailscale** estiver instalado e logado, a Centralis pede que ele conecte a VPN quando o Wi-Fi tem internet e não há VPN ativa. Com a opção desligada, ela não mexe no Tailscale.

A sincronização do relógio por `su` (root) vem desligada.

## Limitações conhecidas

- Testado em um só modelo de central. Rádio, Bluetooth, áudio e sinais do carro usam interfaces **não documentadas** da Topway e podem mudar entre firmwares.
- Após a remoção do mapa e da voz, o app abriu sem travar na central, mas os demais recursos não foram todos retestados nela.
- A entrada AUX nunca foi testada no carro. A central de teste não detecta o plugue.
- O sinal de freio de mão não mudava na instalação testada.
- O scanner Wi-Fi foi testado só com simulador; no carro, o teste foi com Bluetooth LE.
- Em alguns firmwares o aplicativo de rádio de fábrica pode reabrir por cima.
- Os comandos de teste por `adb shell am start ... --es` (por exemplo, `obd_wifi`) só funcionam no build `debug`.
- O app permite tráfego HTTP sem criptografia (necessário para alguns streams e scanners).
- As web rádios dependem de endereços de terceiros, que podem parar de funcionar.
- Sem o player embutido não há fila, ordem aleatória nem retomada de música ao ligar (só do rádio). No gerenciador de arquivos, cada áudio toca sozinho.

## Como compilar

1. Informe onde está o Android SDK: copie o exemplo e ajuste `sdk.dir` (ou defina `ANDROID_HOME`).
   ```bash
   cp local.properties.example local.properties
   ```
   A chave `termux.sshPubKey` é opcional (a variável de ambiente `TERMUX_SSH_PUBKEY` também serve).
2. Ajuste `OwnerDefaults.kt` com a sua cidade e as suas rádios.
3. Compile:
   ```bash
   ./gradlew :app:assembleCar -Pcentralis.abi=armeabi-v7a
   ```
   No Windows use `gradlew.bat`. O APK sai em `app/build/outputs/apk/car/`.
4. Testes: `./gradlew :app:testDebugUnitTest`

O tipo `car` é o usado na central: não depurável, sem R8 e **assinado com a chave de depuração do seu computador**. Não há chave de publicação neste repositório. Se instalar de outro computador, o Android exige desinstalar antes (os dados são apagados).

Este repositório compila (`:app:assembleCar`) e os testes JVM passam. O APK gerado a partir dele **ainda não foi instalado em uma central**.

## Estrutura do projeto

```
app/                 launcher (Kotlin, Jetpack Compose, Hilt)
  core/              áudio, bt, rádio, obd, telemetria, sistema, preferências
  ui/                cockpit, rádio, telefone, veículo, apps, ajustes
  src/test/          testes JVM
docs/                compatibilidade
gradle/              versões e wrapper
```

## Licença

[PolyForm Noncommercial 1.0.0](LICENSE). O que vale é o texto em inglês do arquivo `LICENSE`; isto é só um resumo.

- **Pode:** uso pessoal, estudo, modificar e compartilhar de graça, mantendo a licença e o aviso `Required Notice`. A licença também permite o uso por organizações sem fins comerciais, como instituições de ensino, caridade e órgãos públicos.
- **Não pode sem autorização por escrito do autor:** vender o app ou versões modificadas, vender centrais com ele instalado, cobrar para instalar, ou usá-lo em produto ou serviço pago.
- O nome **Centralis** e o seu ícone: a licença do código não dá direito de usá-los para vender ou promover outros produtos.
- **Componentes de terceiros têm as licenças deles**, e as restrições não comerciais não se aplicam a eles. Veja [NOTICE](NOTICE).
