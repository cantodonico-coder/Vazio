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

## Características (v1.9)
- Passa para o próximo Short quando o vídeo termina (lê o tempo na tela; sem tempo fixo). Se o texto do tempo parar de atualizar, usa a duração lida do próprio vídeo como reserva
- Assistente na primeira abertura: só a Acessibilidade é obrigatória (com ajuda para "configuração restrita")
- Tela simples (Ligar/Desligar, Abrir Shorts) + **Avançado**: espera entre vídeos, pular Shorts longos, parar após N vídeos/minutos, diagnóstico copiável
- Bloco nas Configurações Rápidas para ligar/desligar
- Botão **"Desligar para usar o banco"** (o serviço se desliga sozinho) e tela "Ligar de novo"
- **Pular anúncio:** nos vídeos do YouTube, toca sozinho no botão "Pular anúncio" quando ele aparece (liga/desliga próprio, conta quantos pulou). Anúncio sem botão não é mexido
- Se você passar um Short com o dedo antes do fim, o app percebe e não passa o próximo junto
- Funciona em tela cheia e tela dividida (acha a janela do YouTube e desliza dentro dela)
- APK com chave fixa: atualizações instalam por cima
- Sem anúncios, não envia nada para a internet

## Limitações conhecidas
- **Apps de banco (Nubank e outros)** bloqueiam o acesso enquanto um app de fora da Play Store usa a Acessibilidade (proteção contra golpes). Desligue o app antes de abrir o banco; o atalho das teclas de volume do Android facilita
- **Janela pop-up pequena:** o YouTube esconde o tempo do vídeo, então o app não sabe quando o Short termina e não passa. Use tela cheia ou tela dividida.
- Lê o tempo em português, espanhol e inglês (outros idiomas do YouTube podem falhar)
- Mudanças na tela dos Shorts em atualizações do YouTube podem exigir ajuste
- Apps instalados fora da Play Store pedem "Permitir configurações restritas" (Android 13+)
- Só YouTube Shorts (não TikTok/Reels). Não existe versão para iPhone

Como detecta o fim do Short:
- Lê o texto de tempo da barra dos Shorts (ex.: "0 minutos 32 segundos de 1 minuto 2 segundos") e passa no fim ou quando o vídeo volta ao começo
- Reserva opcional: MediaSession do YouTube (acesso a notificações, em Avançado)
- Ao bater limite de vídeos/minutos: desliga e volta para a tela inicial
