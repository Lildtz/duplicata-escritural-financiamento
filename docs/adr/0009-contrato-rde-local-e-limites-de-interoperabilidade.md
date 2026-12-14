# ADR 0009 — Contrato RDE local e limites de interoperabilidade

**Status:** Aceito para a 5.4.6.4. As duas consultas HTTP do subconjunto local estão implementadas na Signatária simulada.

**Data:** 2026-12-09

## Contexto

O Manual de Operações B3 v5.1 descreve duas consultas de Carteira nos
§§ 8.2.4 e 8.2.5. O manual lista campos, mas não estabelece a base de
todos os totalizadores nem resolve toda a estrutura do payload. O
schema detalhado exige acesso ao pacote. A Signatária tem fatos
nominais e evidências financeiras de uma fotografia local imutável.

## Decisão

1. Oferecer as duas rotas GET como subconjunto próprio da Agenda Online
   ativa. Conservar os parâmetros e campos públicos sustentados pela
   fotografia. Identificar os agregados internos com nomes locais,
   mantendo valor nominal, principal remanescente, principal pago,
   principal comprometido e principal sob o conjunto dos efeitos
   em medidas distintas.
2. Retornar HTTP 200 para a fotografia legível, inclusive quando as
   medidas locais estão legitimamente desconhecidas ou contraditórias.
   Só a variante comprovada contém valor. O metadado financeiro
   distingue fotografia legada de versionada. Corrupção ou versão
   incompatível retorna 500. Falha técnica transitória retorna 503.
3. Agregar por Carteira e Unidade representada, antes da seleção por
   IUD e vencimento. A busca pede IUD exato e pagina até um resultado.
   Os metadados da página contam a seleção. Os montantes refletem
   o recorte inteiro da Carteira ou da Unidade.
4. Compor os dados nominais e financeiros em uma única transação
   autorizada pelo Opt-in original, com lock compartilhado e revalidação
   final. Usar os itens persistidos. O acesso por concessão revogada ou
   expirada tem a mesma resposta que o recurso alheio ou inexistente.
   Preservar as fronteiras dos ADRs 0005 e 0008.

## Alternativas e consequências

| Alternativa | Consequência |
| --- | --- |
| Reproduzir o payload oficial por presunção | Exigiria fabricar valores ou classificar duplicatas quando faltam fatos e definições contratuais. |
| Expor somente a projeção nominal | Preserva a exatidão, mas perde medidas comprovadas que o simulador já materializa. |
| Expor o subconjunto com estados de suficiência | Dá um contrato consumível e auditável. Exige que o cliente reconheça os campos locais e trate ausência legítima de valor. A leitura percorre a fotografia para preservar os totais e validar alocações compartilhadas. |

## Limites e revisão

O contrato não certifica conformidade integral com a B3. Os totalizadores
públicos de livres e comprometidas, o inventário de UDs sem Duplicatas
emitidas, os atos e contratos, e a interoperabilidade real dependem de
evidências próprias. O adapter do Banco DUP exige aceite específico e
evolui pelo contrato HTTP aprovado, sem compartilhar bancos, mensageria
ou modelos internos. Kafka fica restrito à instituição que o operar.
Rever a decisão ao obter schema aplicável, novas evidências de negócio
ou requisitos de escala que mudem o custo da transação.

[Manual B3 v5.1, 03/08/2026, §§ 8.2.4–8.2.5](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=62) ·
[Guia das consultas de Carteira](../agenda-online.md#consultas-de-carteira) ·
[ADR 0005](0005-independencia-institucional-e-mensageria-interna.md) ·
[ADR 0008](0008-imutabilidade-da-fotografia-financeira-da-agenda.md)

## Decisão complementar para a 5.4.7

A Architecture Review aprovou uma porta interna específica para o RDE local
no Banco DUP. `GatewayRde` representa comandos assíncronos e leituras de
fotografias. `GatewayRegistradora` continua atendendo ao contrato legado.
Ambas as implementações reutilizam o cliente HTTP da Signatária contratada,
com modelos próprios do Banco DUP e uma chamada por operação. A 5.4.8
responde pela integração vertical e pela orquestração. [Adapter RDE](../adapter-rde-banco-dup.md)

A Architecture Review da 5.4.8 aprovou a composição em serviço de aplicação
interno e transitório. A submissão devolve recibo e a retomada usa leituras
com limite. O Banco DUP correlaciona as referências públicas pelo contrato
local. A decisão de acesso permanece na Signatária durante cada leitura.
