# Consulta regulatória local

O incremento 1 do [ADR 0016](adr/0016-consulta-regulatoria-local.md) oferece busca lexical offline em fichas sobre Opt-in, Opt-out e Agenda Online. A CLI retorna notas de referência autorais com links para os dispositivos e páginas oficiais. Consulte a fonte citada para ler o texto integral.

## Execução

```powershell
.\gradlew.bat :duplicata-escritural-regulacao-mcp:installDist
.\duplicata-escritural-regulacao-mcp\build\install\duplicata-escritural-regulacao-mcp\bin\duplicata-escritural-regulacao-mcp.bat 'agenda online'
.\duplicata-escritural-regulacao-mcp\build\install\duplicata-escritural-regulacao-mcp\bin\duplicata-escritural-regulacao-mcp.bat 'lei art. 3' --em 2019-04-20
```

No Linux, use `./gradlew` e o script em `bin/duplicata-escritural-regulacao-mcp`. Com a distribuição preparada e Java 21 disponível, a consulta lê apenas o catálogo local. Use palavras-chave ou um localizador como `resolucao art. 26`. A busca ignora acentos, caixa, pontuação e palavras comuns, exige todos os termos restantes e prioriza coincidências no localizador. Exibe até cinco fichas. Paráfrases podem exigir uma nova consulta com os termos da fonte.

Sem data de referência, a CLI encontra ocorrências no catálogo e exibe separadamente a vigência documentada e a cobertura temporal verificada. Com `--em AAAA-MM-DD`, inclui somente fichas cujo intervalo verificado cubra a data. A consulta da fonte e o início da vigência documentam fatos distintos da continuidade do texto entre essas datas. A ausência de correspondência e a falta de cobertura temporal têm mensagens distintas. Ambas são resultados válidos (código de saída 0). O código 2 indica argumentos inválidos e o código 3 indica catálogo inválido ou indisponível.

## Fontes e redistribuição

| Fonte | Edição e localizadores |
|---|---|
| Lei nº 13.775/2018 | Publicação original de 21/12/2018, arts. 3º e 13. O início registrado aplica a vacância do art. 13 pela contagem do art. 8º, § 1º, da LC nº 95/1998. [Câmara dos Deputados](https://www2.camara.leg.br/legin/fed/lei/2018/lei-13775-20-dezembro-2018-787500-publicacaooriginal-157047-pl.html) · [LC nº 95/1998](https://www.planalto.gov.br/ccivil_03/leis/lcp/lcp95.htm#art8) |
| Resolução BCB nº 339/2023 | Versão 6 do texto consolidado, atualizada em 18/12/2026, art. 26, III e § 3º, e art. 30, § 1º, III. [Banco Central](https://www.bcb.gov.br/estabilidadefinanceira/exibenormativo?numero=339&tipo=Resolu%C3%A7%C3%A3o%20BCB) |
| Convenção de Duplicatas Escriturais | Edição de 29/11/2024, Anexo I, §§ 13.1–13.5. [PDF oficial](https://www.bcb.gov.br/content/estabilidadefinanceira/spb_docs/convencoes/Conven%C3%A7%C3%A3o%20entre%20Entidades%20Registradoras%2C%20Deposit%C3%A1rios%20Centrais%20e%20Escrituradores%20-%20Duplicatas%20Escriturais.pdf#page=271) |
| Manuais públicos da B3 | Manual de Normas de 30/06/2026, arts. 39–40, e Manual de Operações V5.1 de 03/08/2026, §§ 8.1.1, 8.1.4–8.1.6 e 8.2.1–8.2.2. Os localizadores distinguem páginas impressas e posição no PDF quando diferem. [Manual de Normas](https://www.b3.com.br/data/files/A4/93/09/70/05510A1094DCD8F9AC094EA8/Manual%20de%20Normas%20de%20Duplicata%20Escritural%20-%2030062026%201.pdf#page=27) · [Manual de Operações](https://www.b3.com.br/data/files/B0/12/E1/EE/199CF91094DCD8F9AC094EA8/Duplicata%20Escritural%20-%20Manual%20Operacional.pdf#page=50) |

O art. 8º, IV, da Lei nº 9.610/1998 exclui os textos de leis, regulamentos e demais atos oficiais da proteção autoral. A exceção foi considerada para o texto legal e o normativo. Os termos de uso da B3 restringem a utilização do material do site e a publicação pública da Convenção no portal do BCB não demonstrou licença de redistribuição. O repositório e a distribuição contêm apenas fichas autorais e referências. [Lei nº 9.610/1998](https://www2.camara.leg.br/legin/fed/lei/1998/lei-9610-19-fevereiro-1998-365399-normaatualizada-pl.html) · [Termos de uso da B3](https://www.b3.com.br/pt_br/termos-de-uso-e-protecao-de-dados/termos-de-uso/)

## Revisão do catálogo

O [TSV](../duplicata-escritural-regulacao-mcp/src/main/resources/br/com/duplicataescritural/regulacao/catalogo.tsv) usa UTF-8 e LF, com um registro por ficha. `sha256Fonte` refere-se aos bytes da fonte oficial consultada, sem o fragmento de página. O hash corresponde ao HTML da publicação da Lei no portal da Câmara, ao JSON que fornece o texto consolidado da Resolução BCB nº 339 e ao PDF dos manuais e da Convenção. O valor `-` designa hash de origem indisponível, início de vigência desconhecido ou fim de vigência sem registro, conforme a coluna. [JSON oficial da Resolução BCB nº 339](https://www.bcb.gov.br/api/conteudo/app/normativos/exibenormativo?p1=Resolu%C3%A7%C3%A3o%20BCB&p2=339)

1. Consulte fontes oficiais e confira edição, localizador e vigência de cada ficha. Preencha `coberturaDesde` e `coberturaAte` com as datas inclusivas que a curadoria verificou, limitadas à vigência documentada quando conhecida e à data de consulta. Repita a data para cobertura de um único dia ou use `-` nos dois campos se a cobertura for desconhecida. Guarde os originais fora do Git e calcule o hash sobre os bytes recebidos, quando disponíveis. Use um novo ID se preservar uma edição anterior junto da nova.
2. Prepare `catalogo.tsv` e `catalogo.sha256` em um diretório candidato. O segundo arquivo contém somente o SHA-256 hexadecimal minúsculo do TSV. O hash valida a identidade da edição candidata. A procedência do catálogo depende da revisão do par de arquivos.
3. Consulte o candidato com `--catalogo DIRETORIO`. A CLI rejeita o catálogo inteiro se a integridade ou a estrutura falhar. Para retornar à edição empacotada, omita o parâmetro. Para retornar a outra edição aprovada, aponte para seu diretório.
