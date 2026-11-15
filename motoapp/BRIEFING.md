# Corrida Certa: briefing da 1ª rodada

App Android pessoal pra motoboy que roda em vários apps (iFood, Keeta, Uber Moto/Flash, 99).
Objetivo: saber **quanto sobra de verdade** (R$/km e R$/hora líquidos), não só quanto entrou.

## Problema
- Cada app mostra os próprios ganhos, mas ninguém soma tudo nem desconta gasolina e desgaste.
- Não dá pra saber qual app, qual horário e qual tipo de corrida compensa.
- Nenhum desses apps tem API aberta pro entregador, então os dados precisam ser capturados no celular.

## Escopo da v1 (esta entrega)
| Função | Como funciona |
|---|---|
| **Turno com GPS** | Botão iniciar/encerrar. Um serviço em primeiro plano mede os km pelo GPS, inclusive com a tela desligada. Filtra leituras imprecisas (>25 m) e saltos acima de 160 km/h. Retoma o turno se o app for fechado. |
| **Ganhos** | Lançamento por app (valor + nº de corridas), corrida a corrida ou o total do dia. |
| **Abastecimento** | Valor pago + preço/litro, e o app calcula os litros. Com 2 ou mais abastecimentos de tanque cheio, calcula o **consumo real em km/l** pelos km do GPS. |
| **Despesas** | Categorias (manutenção, pneu, alimentação, celular...). |
| **Painel** | Hoje/semana/mês: lucro líquido, bruto, R$/km e R$/hora líquidos (com cor verde/amarelo/vermelho comparando com seu mínimo), km, tempo online, gasolina estimada, desgaste, custo por km, ranking por app, média por corrida. |
| **Meta diária** | Barra de progresso e "faltam X, ~Yh no seu ritmo". |
| **Ajustes** | Consumo, preço da gasolina, desgaste por km, meta diária, mínimo R$/km. |
| **Exportar** | CSV compartilhável (WhatsApp, Drive, e-mail), que também serve de backup. |

### Contas
- Gasolina estimada = km ÷ km/l × preço do litro
- Desgaste = km × R$/km de manutenção (padrão R$ 0,12)
- Líquido = bruto − gasolina − desgaste − outras despesas

### Fora da v1
- Ler ganhos automaticamente dos apps (v2)
- OCR de print da tela de ganhos (v1.1)
- iPhone (o iOS não permite ler outros apps)

## v2 beta (já incluída): leitor de ofertas
- Ative em **Ajustes → Leitor de ofertas**: "Leitura de tela" (acessibilidade) e "Leitura de notificações".
- Quando aparece uma oferta (na tela ou por notificação), o app pega o maior valor em R$ e soma as distâncias (coleta + viagem). Depois calcula o **R$/km líquido** (já descontando gasolina e desgaste) e:
  - fala no fone: "Uber. 14 e 50. 7,5 quilômetros. Líquido 1 e 62 por quilômetro. Compensa.";
  - mostra um balão verde/amarelo/vermelho no topo da tela por 9 s (toque pra fechar);
  - opcionalmente abre o app da oferta quando ela é boa. **Nunca aceita.**
- Na leitura de tela, só considera oferta se houver "aceitar/recusar" no card, pra não falar sempre que você abre a tela de ganhos.
- **Capturas:** cada oferta lida fica salva (texto bruto + resumo) em "Ver capturas", pra calibrar a leitura de cada app. A heurística é genérica até a gente ver as telas reais.
- Android 13+: se a acessibilidade aparecer como "configuração restrita", vá em Apps → Corrida Certa → ⋮ → *Permitir configurações restritas*.

## Roadmap
- **v1.1:** OCR de print de ganhos; gráfico por dia/hora; backup automático.
- **v2:** leitura automática das notificações (*NotificationListener*) e das telas de oferta e resumo (*serviço de acessibilidade*) de cada app, com ganho lançado sozinho.
- **v2.5: avaliador de oferta.** Quando chega uma oferta (inclusive do Uber com você no meio de uma corrida do 99), o app:
  - lê valor, distância até a coleta e da viagem;
  - **fala no fone**: "Uber, coleta a 1,2 km, 14 reais, R$ 1,95 por km, compensa";
  - mostra um balão verde/vermelho por cima da tela;
  - traz o app da oferta pra frente, com o aceitar à vista.
  - **Nunca aceita sozinho:** clique automático é motivo de bloqueio de conta.
- **v3:** melhores horários e regiões a partir do seu histórico; previsão do dia.

## Riscos e decisões
- **Termos de uso:** a v2 lê a tela dos apps, o que é zona cinzenta. Mitigação: só leitura, nada de clique automático, dados só no aparelho.
- **Bateria:** o GPS a cada 2 s gasta bateria. Recomenda-se carregador na moto e tirar o app da otimização de bateria.
- **Privacidade:** tudo fica local (SQLite), sem servidor e sem conta.

## Técnico
- Kotlin + Jetpack Compose, minSdk 26 (Android 8+), SQLite puro, LocationManager (sem Google Play Services).
- APK compilado pelo GitHub Actions (`.github/workflows/motoapp-apk.yml`) e publicado como *release* do repositório.
- Chave de assinatura fixa (`app/debug.keystore`), pra atualizar sem desinstalar e sem perder dados.

## Como testar
1. Baixe o APK na página de *Releases* do repositório, pelo celular.
2. Permita "instalar apps desconhecidos" pro navegador e instale.
3. Abra, vá em **Ajustes** e coloque o consumo da sua moto e o preço da gasolina.
4. **Turno → Iniciar**, permita a localização e rode. Lance os ganhos em **Lançar**.
5. Configurações do Android → Apps → Corrida Certa → Bateria → **Sem restrições**.

### O que observar no teste
- Os km do GPS batem com o hodômetro da moto? (diferença de até ~5% é normal)
- O turno continua contando com a tela desligada por muito tempo?
- Quanto de bateria gasta por hora?
- Que informação você sentiu falta no painel?
