# NERO — publicidade híbrida

## Seleção de anúncios
- Somente Free confirmado, na tela de Início ou Busca, fora de edição, player imersivo, dialogs e spot em andamento.
- AdMob nativo tem precedência. Se desabilitado, recusado, sem preenchimento ou sem resposta em 10 segundos, consultar campanha direta ativa. Nunca empilhar os dois formatos no mesmo slot.
- A promoção Premium já existente permanece; se nenhum anunciante direto estiver contratado, nenhum cartão patrocinado vazio é exibido.
- Banners, intersticiais e spots existentes não foram alterados. Intersticiais continuam limitados pela cadência e estado seguro do player.

## Administração
Tabela `public.nero_ad_campaigns_v1` no Supabase do NERO. A aplicação não recebe chaves de administração e não possui permissão de escrita.
O administrador cadastra advertiser, headline, body, cta, destination_url, starts_at, ends_at e priority; deixa enabled=false enquanto revisa e habilita somente campanhas contratadas/aprovadas. A maior prioridade vence; em empate, a campanha iniciada mais recentemente. Para suspender campanha, desative enabled. Cliente atualizado em até um minuto após presença na superfície de fallback.
O banco expõe somente campanhas habilitadas e dentro da validade. Somente URLs HTTPS de destino público, sem credenciais na URL. CTA abre navegador somente mediante toque.
Não há dados de audiência, rastreamento individual, cobrança por impressão, medição auditada ou pagamento de anunciantes nesta etapa. Nenhum anunciante fictício foi cadastrado.
O APK de revisão continua com unidades AdMob de demonstração. Monetização real exige aprovação comercial e prévia QA em dispositivo de teste da conta. Publicação na loja não é realizada pelo workflow.
