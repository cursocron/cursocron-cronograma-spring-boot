# Contrato REST: Propriedade e Isolamento por Usuário

## Contexto de autenticação

- Autenticação continua sendo a sessão HTTP existente em `/api/v1/auth/login`; chamadas da aplicação incluem cookie de sessão e token CSRF nos métodos mutáveis.
- As rotas de domínio exigem sessão autenticada.
- O proprietário é inferido da sessão. Nenhum endpoint aceita `ownerUserId`, `userId` ou equivalente para escolher o escopo.

## Semântica por rota

| Família | Endpoints existentes | Regra de escopo |
|---|---|---|
| Planos e KPIs | `/api/v1/plans`, `/api/v1/plans/{planId}`, `/kpis` | Listar e consultar somente planos do usuário autenticado; criar atribui owner no servidor. |
| Tópicos | `/api/v1/plans/{planId}/topics`, `/api/v1/topics/{topicId}` | O plano e o tópico devem pertencer ao owner da sessão. |
| Cronogramas | `/api/v1/schedules`, `/api/v1/schedules/{scheduleId}` | Listas filtradas pelo owner do plano; ID direto autorizado por esse plano. |
| Sessões | `/api/v1/sessions`, `/api/v1/sessions/{sessionId}` | Listas e mutações limitadas ao owner do plano/schedule da sessão. |
| Hoje e calendário | `/api/v1/today` | Todos os dados e conflitos considerados pertencem a planos do usuário atual. |
| Histórico | `/api/v1/plans/{planId}/history` | O plano deve pertencer ao owner; paginação/agregação não atravessa proprietários. |

## Respostas de autorização

- `401 Unauthorized`: sessão ausente, expirada ou inválida.
- `404 Not Found`: plano ou recurso filho inexistente **ou** pertencente a outra conta. A resposta não deve indicar qual caso ocorreu.
- `400 Bad Request`: payload inválido, inclusive qualquer campo de owner que não faça parte do contrato.
- Sucesso: mantém códigos e formatos atuais; não precisa expor `ownerUserId` nas respostas.

## Invariantes de consistência

- Verificar ownership antes de executar qualquer alteração, exclusão, registro de execução ou reagendamento.
- IDs de recursos filhos devem ser resolvidos com o escopo do proprietário por consulta/join, evitando carregar por ID sem autorização.
- Resumos, KPIs, calendário, conflitos e logs devem usar o mesmo escopo autenticado.
- Registro e login existentes continuam públicos/autorizados conforme `SecurityConfig`; não são alterados por este contrato.
