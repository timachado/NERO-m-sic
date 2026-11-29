# NERO Identify — homologação 244 e operação sem custo adicional

2026-11-29: proprietário confirmou a homologação Android da Build 244 (1.4.3) e informou que não possui orçamento para contratar AudD neste momento. Candidata assinada: execução 46255371276, artefato 15307833243, commit 61866dbae9a274a531ea36268272b72e4b993cf7. Smart Lyrics e Intelligence preservados. Não repetir testes já aprovados nem substituir o APK comercial 242 por uma variante com recursos removidos.

## Decisão
- Manter a avaliação privada AudD nas contas autorizadas, sem ampliar a allowlist, sem cobrança e sem aumentar o teto de 200 tentativas globais, 10 por conta. A franquia do fornecedor é limitada e temporária; confirmar validade no painel antes de novas consultas. Não tratar o trial como licença de produção.
- Versão pública 242 (1.4.1) permanece estável.
- Nenhuma assinatura, credencial, tabela, função Edge, OTA, notificação ou release alterada nesta etapa.

## Alternativas verificadas
- AudD: trial de avaliação, não produção; https://audd.io/ e https://audd.io/pricing/.
- ACRCloud: avaliação de 14 dias; https://www.acrcloud.com/music-recognition/.
- AcoustID: serviço gratuito para aplicações não comerciais; https://acoustid.biz/.
- ShazamKit Android: exige token de desenvolvedor Apple para o catálogo Shazam; https://developer.apple.com/shazamkit/android/.
- audfprint: motor open source para catálogo de referência próprio, não fornece catálogo comercial global; https://github.com/dpwe/audfprint. Um catálogo autorizado de artistas independentes é opção futura, mas não equivale à cobertura AudD.

## Próximo caminho sem custo
Solicitar à AudD autorização expressa de produção limitada ou crédito para desenvolvedor independente, sem cartão, renovação ou excedentes. Manter a integração testada até resposta. Caso não haja autorização, avaliar reconhecimento de catálogo próprio/autorizado como recurso separado, sem prometer cobertura universal. Nenhuma nova API de produção gratuita com cobertura equivalente foi confirmada.

## Publicação autorizada pelo proprietário
29/11/2026: proprietário solicitou explicitamente lançar a versão para os usuários. Promover o APK original homologado 244, sem recompilação ou alteração de recursos. Identify continua exclusivamente em avaliação nas contas previamente autorizadas; notas públicas deixam essa restrição explícita. Não ampliar allowlist, cota, acesso comercial ao AudD, pagamento ou configuração Supabase. Smart Lyrics e Intelligence permanecem ativos. Publicação OTA e FCM seguem verificações existentes; nenhuma alegação de disponibilidade geral de Identify.
