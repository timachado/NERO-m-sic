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

## Decisão de lançamento
Proprietário reiterou autorização explícita para distribuir a Build 242 integral, sem desativar recursos homologados. Build 243 descartada. Publicação da integração com a API registrada, sem alegar licença do catálogo de letras; direitos de conteúdo não confirmados independentemente. Promover exclusivamente o artefato assinado da execução 46233631844, commit 6ffd8f879350d3fac3cb73a38196ad4af775db26, pelo modelo de publicação 226 existente, mantendo certificado, hash, versão, ambiente nero-release, OTA e FCM condicionados às verificações. Nenhuma alteração no APK homologado.
