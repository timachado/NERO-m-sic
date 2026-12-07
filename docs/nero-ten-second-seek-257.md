# Build 257 — retroceder e adiantar 10 segundos

Solicitação: manter faixa anterior/próxima e acrescentar ±10 s ao player. Botões independentes ao lado do play/pause no player principal e vídeo tela cheia; layout adaptado a telas pequenas, rótulos acessíveis. Usa posição e duração atuais do controlador, restringe ao item ativo e aos limites, verifica permissão Premium existente, comando Media3, duração válida e item seekable; bloqueia seguidores do Together. Não inicia reprodução nem substitui a fila. Sem alterações de backend, preços, planos ou notificações. Free mantém regra vigente de ajuste de posição exclusivo Premium. Build 256 comercial permanece íntegra. Teste unitário do cálculo; homologação Android necessária.

## Correção da CI 47866344206
Kotlin bloqueou maxWidth implícito no RowScope aninhado (DSL marker). Capturar narrowControls no BoxWithConstraintsScope externo e reutilizar a variável local. Sem mudanças nos controles, permissões ou testes. Revalidar compilação, lint, testes e assinatura.
