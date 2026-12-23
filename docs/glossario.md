# Glossário do projeto

| Termo | Significado |
|---|---|
| Usuário | Pessoa que faz um pedido à CLI ou confirma as premissas de uma simulação. A identidade autenticada e seu papel continuam definidos pelo contrato de acesso. |
| Interação | Um pedido e seu processamento até a resposta ou o encerramento, inclusive por cancelamento, abstenção ou falha. Uma confirmação pode fazer parte da mesma interação. A etapa de telemetria mantém o identificador `turno`. |
| Sessão | Execução interativa da CLI financeira com `--sessao`. Pode conter várias interações e reter somente as últimas premissas confirmadas conforme o ADR 0017. Uma sessão do protocolo MCP tem seu próprio ciclo de vida. |
| Jornada | Sequência de etapas para realizar um caso de uso. A jornada financeira inclui interpretação, confirmação e chamada MCP quando aplicáveis. A jornada regulatória inclui consulta, recuperação e síntese optativa. |
| Evidência regulatória | Registro curado do catálogo que reúne nota autoral, referência à fonte oficial, localizador e metadados de vigência e cobertura temporal. O contrato MCP mantém o campo `fichas`. |
| Chunk | Segmento de um documento usado como unidade de indexação ou contexto em RAG. Neste projeto, o índice usa um vetor por evidência regulatória curada. |
| Token | Unidade de processamento textual do modelo, medida pelo tokenizador. Token de acesso é uma credencial distinta usada na autenticação. |
| Resultado | Classificação observável de uma etapa ou resposta devolvida por um caso de uso, conforme o contexto. A classificação da inferência pode diferir do resultado da jornada. |
| Busca lexical | Busca por termos no catálogo local, com normalização textual. |
| Busca semântica | Busca por similaridade vetorial, usada como complemento nas condições documentadas. |
| Recuperação | Etapa mais ampla do RAG que seleciona as evidências para a consulta e a síntese. Pode usar busca lexical ou semântica. |

Use **Duplicata** para o ativo consultado ou avaliado, **recebível** para o conceito mais amplo e **título** no contexto de instrumentos ou operações de crédito. Use **administrador local** para provisionamento e **usuário de monitoramento** para acesso técnico. **Sacador**, **Financiador**, **Escriturador**, **Registradora** e **Signatária** designam papéis ou instituições no contexto de negócio. [Modelo de domínio](modelo-de-dominio-e-dados.md) · [Papéis da Signatária](adr/0003-consolidacao-papeis-signataria.md)
