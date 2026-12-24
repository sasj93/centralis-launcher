# Segurança

## Como relatar um problema

Use **Security → Report a vulnerability** neste repositório (relato privado do GitHub). Se o botão não aparecer, abra uma issue pedindo um canal privado, **sem** descrever a falha.

Não publique em issues: chaves, senhas, IPs, número de série, placa, chassi, localização, contatos ou logs sem revisar.

## Pontos de atenção de quem usa

- ADB por rede: desligue quando não estiver usando.
- Ponte SSH pelo Termux: vem desligada. Se ligar, autorize só a sua chave; o app também passa a pedir que o Tailscale, se instalado, conecte a VPN.
- O build `debug` aceita comandos de teste por intent na tela principal; não o use no dia a dia.
- O app permite HTTP sem criptografia e usa interfaces internas do fabricante da central.

É um projeto pessoal, sem garantia de prazo de resposta.
