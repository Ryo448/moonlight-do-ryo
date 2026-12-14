# Moonlight Velvet

Moonlight Velvet é um cliente Android de código aberto para transmitir jogos, aplicativos e a área de trabalho do PC. Baseado no Moonlight para Android, o Velvet reúne três modos de toque, controles de mouse e teclado e ajustes de tela durante a transmissão. A interface usa Material 3 e oferece temas claro e escuro.

[Baixar o APK do Moonlight Velvet](https://github.com/Ryo448/moonlight-do-ryo/releases/latest) · [Releases do Sunshine recomendado](https://github.com/Ryo448/Sunshine-do-ryo/releases)

## Instalação

O Moonlight Velvet requer Android 5.0 ou superior. No PC com Windows x64, recomendamos as versões modificadas do Sunshine preparadas para o Velvet. As duas incluem melhorias na entrada de mouse e no toque, além de compatibilidade com a sincronização da área de transferência do app.

| Seu PC | Versão recomendada |
| --- | --- |
| Instalação comum do Sunshine | [Sunshine para Windows x64](https://github.com/Ryo448/Sunshine-do-ryo/releases/tag/sunshine-windows-17189b4) |
| PC que já usa o DuoStream | [Sunshine Duo para Windows x64](https://github.com/Ryo448/Sunshine-do-ryo/releases/tag/sunshine-duo-windows-babf63c), atualizador para uma instalação existente do DuoStream |

1. Instale no PC a variante correspondente ao seu ambiente.
2. Baixe o arquivo `moonlight-velvet-*.apk` em **Assets** na [página de releases do Moonlight Velvet](https://github.com/Ryo448/moonlight-do-ryo/releases) e instale-o no Android.
3. Abra o app, selecione o PC e confirme no Sunshine o PIN exibido para parear. Se o PC não aparecer, adicione-o pelo endereço IP ou nome de host.
4. Abra um jogo ou a área de trabalho e use o menu flutuante para configurar **Modo de toque**, **Teclado**, **Tela** e **Extras**.

## Modos de toque

| Modo | Como funciona |
| --- | --- |
| **Trackpad** | Deslize o dedo para mover o cursor relativamente à posição atual. Toque para clicar, toque duas vezes para abrir e use dois dedos para clicar com o botão direito ou rolar. |
| **Toque direto** | Posiciona o cursor do mouse no ponto tocado e permite clicar diretamente na imagem do PC. |
| **Tela sensível** | Envia os contatos ao PC como eventos de toque nativos, incluindo gestos com vários dedos. Permite ajustar a sensibilidade por região e reduzir a oscilação em toques longos. |

No **Trackpad**, toque uma vez e, logo em seguida, mantenha o segundo toque parado até sentir a vibração. Em seguida, mova o dedo para arrastar. Também é possível iniciar o arraste mantendo um único toque pressionado. Dois toques rápidos fazem um clique duplo. Se você deslizar antes de o arraste ser confirmado, o cursor se move livremente.

Com um host compatível, o Velvet pode desenhar o cursor localmente no Android e enviar os contatos do multitoque juntos em cada quadro. O multitoque usa o protocolo padrão com hosts que oferecem toque nativo sem a extensão Velvet. Para usar **Tela sensível**, mantenha **Suporte nativo a caneta/toque** ativado nas configurações de entrada do Sunshine. [Detalhes do protocolo Velvet Multi-Touch Frame](docs/velvet-multitouch-protocol.md)

## Teclado, tela e área de transferência

- **Teclado remoto.** Abra o teclado por botão flutuante ou por gesto. Envie as teclas conforme digita ou revise o texto antes de enviar. O painel também reúne atalhos, teclas especiais e modificadores como Ctrl, Alt, Shift e Win.
- **Tela e vídeo.** Ajuste resolução personalizada, FPS e taxa de bits no perfil rápido. Durante a sessão, altere a orientação e, se habilitado, use a pinça para ampliar e mover a imagem.
- **Área de transferência.** Com uma das versões recomendadas do Sunshine, abra **Extras → Sincronizar área de transferência** durante a sessão. O texto copiado no PC fica disponível para colar no Android. A sincronização é opcional e vem desativada por padrão.

## Compilação local

Instale o Android Studio, o Android SDK 34 e o NDK `27.0.12077973` pelo SDK Manager. Clone a branch `keyboard` com os submódulos.

```bash
git clone --branch keyboard --recurse-submodules https://github.com/Ryo448/moonlight-do-ryo.git
cd moonlight-do-ryo
```

Abra o projeto no Android Studio ou gere o APK de desenvolvimento pelo Gradle.

**Windows**

```powershell
.\gradlew.bat :app:assembleNonRootDebug
```

**Linux e macOS**

```bash
./gradlew :app:assembleNonRootDebug
```

O APK é gerado em `app/build/outputs/apk/nonRoot/debug/`.

## Créditos e licença

O Velvet é mantido por Ryo448 e deriva do Moonlight para Android e do fork Enhanced MultiTouch de TrueZhuangJia. O Moonlight original foi desenvolvido por Cameron Gutman, Diego Waxemberg, Aaron Neyer, Andrew Hennessy e outros contribuidores. [Moonlight para Android](https://github.com/moonlight-stream/moonlight-android) · [Enhanced MultiTouch](https://github.com/TrueZhuangJia/moonlight-android-Enhanced-MultiTouch)

O código é distribuído sob a GNU General Public License, versão 3. [Texto da licença](LICENSE.txt)
