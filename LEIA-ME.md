# Shorts Auto Next

**Página de download para usuários:** https://cantodonico-coder.github.io/Vazio/

## PC — extensão (Chrome/Edge)
1. Descompacte a pasta `extensao`
2. Abra `chrome://extensions` (ou `edge://extensions`)
3. Ative **Modo do desenvolvedor**
4. **Carregar sem compactação** → selecione a pasta `extensao`
5. Abra youtube.com/shorts → botão vermelho no canto inferior esquerdo

Controles:
- Botão flutuante ou **Alt+Shift+S** → liga/desliga
- Ícone da extensão → atraso, pular após X s, parar após N vídeos / N minutos

## Android — app
Gerar o APK (escolha um):
- **GitHub (sem instalar nada):** suba a pasta `android` num repositório → aba *Actions* → workflow "Gerar APK" → baixe o artefato `ShortsAutoNext-apk`
- **Android Studio:** File → Open → pasta `android` → Build → Build APK(s)

Instalar e usar:
1. Instale o APK (permitir "fontes desconhecidas")
2. Abra o app → **Ativar acessibilidade** → Shorts Auto Next → ativar
   - Android 13+: se aparecer "configuração restrita", vá em Configurações → Apps → Shorts Auto Next → ⋮ → *Permitir configurações restritas*
3. Abra os Shorts no YouTube → botão vermelho flutuante (toque = liga/desliga)

Como detecta o fim do Short (v1.2):
- MediaSession do YouTube (precisa do "acesso a notificações"): passa no fim do vídeo ou quando o tempo volta ao começo (= repetiu)
- Se não houver MediaSession: lê a barra de progresso ou o texto de tempo na tela
- Sem tempo fixo. A tela do app mostra o diagnóstico e tem o botão "Copiar diagnóstico"
- Ao bater limite de vídeos/minutos: desliga e volta para a tela inicial
- A partir da v1.2 o APK usa chave fixa: as próximas versões instalam por cima
