# NERO Music — preparação comercial

Base homologada: 1.4.1 (242), commit 6ffd8f879350d3fac3cb73a38196ad4af775db26.

- [x] Build assinada, lint e testes unitários aprovados.
- [x] Integração LRCLIB registrada e smoke test aprovado.
- [x] Proprietário confirmou sincronização real no Android.
- [x] LyricFind removido; preservar cache e limites de acesso.
- [ ] Confirmar direitos de exibição comercial das letras (não confundir cadastro API com licença de conteúdo).
- [ ] Revisar diferença entre main e RC (132 commits à frente, 65 arquivos alterados na inspeção).
- [ ] Preparar candidata comercial com flags corretas; Identify e transcrição experimental desabilitados. Se direitos não confirmados, letras online não entram na edição comercial; manter letras locais/incorporadas.
- [ ] Validar regressões de login, licenças, player, Intelligence, Together, atualização interna e assinatura do APK comercial.
- [ ] Autorizar e executar publicação oficial pelo fluxo existente; validar hash, feed OTA e download; só então enviar uma notificação FCM e atualizar site.

Não publicar o APK piloto 242 diretamente. Não alterar cobrança, credenciais ou dados de produção.

## Preparação comercial 243
Proprietário confirmou prosseguir. Candidata separada 1.4.2/243 para testar configuração comercial, sem flags piloto de letras online, Identify ou transcrição. Código do Smart Lyrics online e RC 242 homologada permanecem preservados. A documentação pública LRCLIB confirma autorização de API, não licença de letras (https://lrclib.net/docs; https://github.com/tranxuanthang/lrclib/issues/134). A variante 243 ainda não é uma substituta integral da RC 242 e não será publicada automaticamente. Validar regressões e decidir como habilitar conteúdo licenciado antes da publicação conjunta. Nenhuma alteração de produção, cobrança, site, OTA ou FCM.
