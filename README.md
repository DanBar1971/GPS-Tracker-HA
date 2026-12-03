# GPS Tracker HA v2.0 — SMART ECO

Android 8+ • Home Assistant • localização adaptativa • sem anúncios nem serviços pagos obrigatórios.

**2.0.0-alpha1 — experimental.** Base própria migrada da edição HTTPS v1.2.0, com package independente para permitir comparar as duas instalações. Requer Google Play Services. Não inicia seguimento sem ação do utilizador.

## Primeira implementação
- Fused Location Provider; baixa precisão em repouso e alta precisão pontual em movimento.
- Repouso: 15 minutos por defeito, configurável. Caminhada/movimento: 120 s. Viagem: 30 s. Carregamento: 10 s. Bateria abaixo de 20% sem carga: 600 s.
- Significant Motion Sensor opcional, sem acelerómetro de amostragem contínua. Se não existir, as verificações periódicas mantêm-se.
- Classificação heurística por velocidade, deslocamento e precisão; não equivale à API Activity Recognition. Android pode atrasar as verificações.
- HTTPS POST compatível com payload da versão anterior, incluindo timestamps e precisão; segredo cifrado no Keystore.
- Backoff de rede, botão de atualização imediata, notificação com Parar.
- Sem envio de coordenadas no GitHub ou telemetria de terceiros adicionada pela app.

## Instalação
GitHub Actions > SMART ECO - Android APK > execução bem-sucedida > Artifacts. Extrair o ZIP e instalar o APK debug. Configurar o URL HTTPS completo do webhook existente e o identificador. Nunca publicar credenciais. O package novo exige configurar de novo. APK de teste; assinatura de produção estável ainda não configurada.

## Roadmap
MQTT TLS (incluindo Discovery), fila offline persistente e cifrada, geofencing, Wi-Fi conhecido, Activity Recognition, perfis configuráveis, arranque opcional após reboot, métricas e testes físicos. Nesta alpha as posições não enviadas são descartadas, não existe fila; não garante rastreio contínuo em Doze ou após morte do processo.

## Referências
- [Colota](https://github.com/dietrichmax/colota): conceito de perfis adaptativos.
- [OwnTracks](https://github.com/owntracks/android): conceito de movimento significativo e futura integração MQTT.
- [Android battery guidance](https://developer.android.com/develop/sensors-and-location/location/battery): prioridades e intervalos.
Implementação original sobre a aplicação do proprietário; nenhum código dos projetos de referência foi copiado. Licença de distribuição por decidir.

## Validação
Testes unitários da política no CI. Meta de consumo adicional <3 pontos percentuais/24h ainda não medida. Testar com ecrã desligado, repouso, viagem, rede indisponível e bateria baixa. Comparar consumo em condições equivalentes, sem executar as duas apps ao mesmo tempo.
