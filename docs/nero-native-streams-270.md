# Build 270 — fontes nativas

Base 269. Corrige limitação de MP4 combinado usando fontes de áudio/vídeo separadas da mesma resposta, MP4/WebM compatíveis e FilteringMediaSource/MergingMediaSource. Mantém resolução de áudio isolado e TV experimental, fila, qualidade e controles. Quando só existe fonte combinada, dois leitores podem carregar a mesma URL, aumentando tráfego. Não inclui manifests HLS/DASH nem alteração do extractor; não garante reprodução de toda faixa ou fonte indisponível. Corrige texto em erro e inclui testes de seleção. Homologação física antes da publicação.
