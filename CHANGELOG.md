# Histórico

O app está na versão 1.0.0 (`versionCode 1`) desde o início; não houve versões numeradas anteriores. As datas abaixo são do desenvolvimento, antes da publicação do repositório.

## 1.0.0

### 06/12/2026
- Removidos: mapa offline, assistente de voz, avisos e bipes, alertas de radar e câmera de ré própria.
- Navegação passa a ser o aplicativo escolhido em Ajustes.
- Listas mais leves no player embutido da versão do autor (não incluído aqui).
- APK para 32 bits caiu de cerca de 74 MB para 24 MB.

### 30/11/2026 a 01/12/2026
- Média de consumo guardada entre viagens e hodômetro corrigido pelo contador da ECU.
- Gerenciador de arquivos, pen drive e entrada AUX.

### 28/11/2026 a 29/11/2026
- Rádio FM nativo e Bluetooth de fábrica na central Topway.
- OBD2 por Bluetooth LE, consumo, abastecimentos e diagnóstico.
- Retomada de rádio ou música ao ligar; redesenho da interface.

### 27/11/2026
- Início do projeto: cockpit, player embutido e rádio.

### Publicação
- O player de música embutido não faz parte da versão pública: a aba Música controla o player ativo ou abre o app escolhido.
- Estações de rádio e coordenadas viraram exemplos editáveis (`OwnerDefaults.kt`).
- Ponte SSH do Termux desligada por padrão, e o Tailscale só é acionado com ela ligada; comandos de teste só no build `debug`.
- Chave SSH deixou de vir no código; agora vem de `local.properties` ou variável de ambiente.
- Removidas as permissões de contatos e de serviço com microfone.
