# Proposta de atualização da Wiki — ADR 0023

**Status** — Proposta para aprovação. As imagens apontam para os arquivos versionados no merge do PR #74.

## Capacidades e contratos

### Como ler os resultados financeiros

O resumo optativo do Banco DUP mostra o desfecho, os valores disponíveis e o alcance da consulta em linguagem de negócio. Na simulação, discrimina o líquido estimado e os custos. No planejamento, mostra se a meta foi atingida entre as Duplicatas consultadas. Quando existe diagnóstico, mostra o melhor líquido admissível e quanto faltou. A leitura descreve uma simulação histórica e não representa aprovação de crédito.

**Simulação com líquido estimado.** A fotografia fictícia resulta em R$ 9.627,35 líquidos, com tarifa explícita de R$ 0,00.

![Líquido estimado de R$ 9.627,35, com desconto, IOF e tarifa zero](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/20e09bd015222f0cfda0642761266bd2834012ab/docs/evidencias/explicabilidade-financeira/simulacao-calculada.png)

**Simulação sem líquido estimado.** A antecipação antes de IOF e tarifa é de R$ 9.700,00. A tarifa desconhecida impede estimar o líquido.

![Antecipação calculada com líquido indisponível por tarifa desconhecida](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/20e09bd015222f0cfda0642761266bd2834012ab/docs/evidencias/explicabilidade-financeira/simulacao-sem-liquido.png)

**Meta não atingida no recorte.** Para a meta de R$ 800,00, a melhor composição admissível no recorte estima R$ 486,87 líquidos. Faltam R$ 313,13.

![Meta de R$ 800,00, melhor líquido admissível de R$ 486,87 e falta de R$ 313,13](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/20e09bd015222f0cfda0642761266bd2834012ab/docs/evidencias/explicabilidade-financeira/planejamento-insuficiente.png)

**Consulta bloqueada.** A leitura interrompida apresenta a mensagem sanitizada de Agenda indisponível para a solicitação.

![Consulta financeira interrompida porque a Agenda está indisponível para a solicitação](https://raw.githubusercontent.com/Lildtz/duplicata-escritural-financiamento/20e09bd015222f0cfda0642761266bd2834012ab/docs/evidencias/explicabilidade-financeira/consulta-bloqueada.png)

[Guia de uso](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/agente-financiamento.md#resumo-de-neg%C3%B3cio-optativo) · [Capturas e reprodução](https://github.com/Lildtz/duplicata-escritural-financiamento/tree/main/docs/evidencias/explicabilidade-financeira)

## Arquitetura

O Banco DUP calcula os resultados em Java. Após validar a resposta MCP, a CLI publica o JSON em `stdout`. Com `--resumo`, a CLI também apresenta os mesmos fatos em `stderr` por formatação determinística em Java. Uma falha nessa formatação produz uma mensagem sanitizada e preserva o JSON e o código de saída. [Arquitetura e sequência da CLI](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/arquitetura.md) · [ADR 0023](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/adr/0023-explicabilidade-dos-resultados-financeiros.md)

## Estado e roadmap

O incremento 1 foi integrado à `main` pelo PR #74. O check **Build e testes** da CI pós-merge foi aprovado e as imagens Banco DUP API, Signatária API e Signatária Worker foram publicadas no GHCR. Os incrementos 2 e 3 dependem da demonstração de benefício adicional para o público de negócio em relação ao resumo Java e de nova revisão. [PR #74](https://github.com/Lildtz/duplicata-escritural-financiamento/pull/74) · [Roadmap](https://github.com/Lildtz/duplicata-escritural-financiamento/blob/main/docs/roadmap.md#explicabilidade-dos-resultados-financeiros)
