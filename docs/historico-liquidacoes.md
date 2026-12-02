# Histórico simulado de liquidações

A posição histórica do Banco DUP é um lote imutável, identificado por origem,
UUID e versão. O simulador está disponível em memória no perfil `local`. Cada
posição é avaliada de forma independente. Diferenças de presença entre
posições não comprovam emissão, liquidação ou estorno.

## Manifesto e cortes

O manifesto é uma expectativa independente da entrega. Ele declara as
obrigações pelo conjunto de origem da escrituração, UUID da duplicata e CNPJ
completo do sacador. Para cada obrigação, relaciona a chave completa de cada
evento esperado, com data efetiva comercial e instante de registro na origem.
Um mapa vazio ligado a uma obrigação declara ausência de movimentos no escopo.
A obrigação ainda precisa estar presente na entrega.

A evidência temporal informa um intervalo efetivo inclusivo, abrangendo o
início de todas as obrigações declaradas até o corte efetivo `E`, e o instante
até o qual a origem consolidou os registros, inclusive o corte `K`. O
validador exige o recebimento de cada evento manifestado cuja data efetiva
seja menor ou igual a `E` e cujo registro na origem seja menor ou igual a
`K`. Um evento manifestado fora dos cortes pode ser omitido. Eventos
entregues precisam corresponder à chave, à obrigação e às datas do manifesto,
inclusive quando estiverem fora dos cortes.

## Liberação da posição

O resultado registra separadamente a declaração da origem, a reconciliação
do manifesto e a suficiência da evidência temporal. Reenvios idênticos são
deduplicados. Conflitos de chave, vínculos e datas geram motivos estruturados.
Quando há vários impedimentos, prevalecem inconsistência, incompletude e
cobertura desconhecida, nessa ordem.

Uma posição declarada completa, reconciliada e com cobertura temporal
suficiente segue para o motor de reconstrução por obrigação. O motor aplica
as regras financeiras e de estorno. Se ocorrer uma falha, a posição inteira
fica inconsistente e nenhum saldo é publicado. A posição válida sem
movimentos é identificada pelo manifesto dentro dos cortes. Uma posição
com amortizado zero após estorno conserva a indicação de que houve movimentos.

A validação comprova a correspondência de identidades, vínculos e datas com o
manifesto simulado. Os valores entregues passam pelas invariantes do motor.
Em uma integração futura, a autoridade da origem sobre o universo, os eventos
e os intervalos declarados dependerá de contrato e permissões próprios.
