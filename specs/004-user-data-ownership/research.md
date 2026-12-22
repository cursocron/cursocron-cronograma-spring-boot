# Pesquisa e Decisões: Isolamento de Dados por Usuário

**Feature**: `004-user-data-ownership`  
**Data**: 2026-12-22

## R1 — Fonte da identidade autenticada

**Decisão**: Reutilizar a sessão HTTP Spring Security existente e derivar o UUID do `AuthenticatedUserPrincipal` no adaptador de segurança. Expor a identidade por uma porta da aplicação (`CurrentUserIdProvider`) e passar o UUID explicitamente aos casos de uso owner-scoped. A aplicação não deve aceitar owner ID do request.

**Racional**: O backend já tem `SecurityConfig`, `AuthController`, `AuthService`, `AppUserDetailsService`, `AuthenticatedUserPrincipal` com UUID e autenticação por sessão. O padrão mantém a identidade confiável na borda HTTP e impede que serviços usem e-mail mutável como chave.

**Alternativas consideradas**:
- Criar autenticação JWT ou trocar o mecanismo de sessão: rejeitado; não necessário para a feature.
- Ler `SecurityContextHolder` em cada serviço: rejeitado por acoplar application/domain a Spring Security.
- Usar e-mail ou `userId` vindo do cliente: rejeitado por não representar autoridade confiável.

## R2 — Onde persistir a propriedade

**Decisão**: Guardar `owner_user_id` em `study_plans` e herdar autorização por `plan_id` nos tópicos, cronogramas, sessões e logs. Todo acesso por ID de filho deve confirmar por consulta que seu plano pertence ao usuário atual.

**Racional**: `study_plans` é o agregado raiz das relações presentes em V1–V4. Uma única coluna evita cópias divergentes de proprietário em todas as tabelas; queries explícitas com owner em repositórios previnem IDOR sem alterar a estrutura conceitual do histórico.

**Alternativas consideradas**:
- Duplicar `user_id` em cada tabela: rejeitado por permitir inconsistência entre o proprietário do plano e o dos filhos, além de aumentar a migração.
- PostgreSQL Row-Level Security: rejeitado para o escopo atual; exigiria propagar contexto de sessão do banco e operar com política/roles distintas, sem substituir a autorização explícita da API.

## R3 — Consulta e autorização

**Decisão**: Usar parâmetros explícitos de owner nas consultas de repositório, por exemplo `findByIdAndOwnerId`, ou `JOIN`/`EXISTS` do recurso filho até `StudyPlan`. Responder `404` para recurso de outro usuário e `401` para ausência de sessão.

**Racional**: Controles feitos apenas no frontend ou após carregar um registro por ID deixam endpoints sujeitos a acesso direto a objeto. Repositórios owner-scoped aplicam a fronteira ao carregar e escrever; `404` evita confirmar existência de objetos alheios.

**Alternativas consideradas**:
- Filtrar apenas as listagens: rejeitado; não protege endpoints de detalhe, alteração ou exclusão por ID.
- Responder `403` com distinção do registro: rejeitado para reduzir exposição da existência do recurso.

## R4 — Migração e dados legados

**Decisão**: Criar migração Flyway V9 aditiva; adicionar FK para `app_users`, atribuir os planos existentes a uma conta designada antes de tornar `owner_user_id` obrigatório e validar zero registros sem proprietário. Não duplicar nem apagar dados/sessões/logs. A seleção do proprietário legado é um requisito de rollout; sem ele, a migração deve falhar de forma explícita se existirem planos antigos.

**Racional**: V8 criou `app_users`, mas V1 criou `study_plans` sem relação com usuários. Os arquivos de migração aplicados não devem ser reescritos; Flyway executa as novas migrações pendentes sobre o estado já migrado. Como os dados compartilhados não registram qual usuário os criou, escolher automaticamente uma conta ou duplicar registros seria uma decisão de produto não sustentada pelos dados.

**Alternativas consideradas**:
- Atribuir automaticamente à primeira conta: rejeitado por inferir proprietário sem evidência.
- Duplicar planos para todas as contas: rejeitado por replicar histórico e metas, criar divergência e ampliar o acesso original.
- Deixar os registros sem proprietário: rejeitado como estado final porque quebra a regra de owner obrigatório; pode ser apenas bloqueio de rollout enquanto a atribuição não for definida.

## R5 — Integridade e índices

**Decisão**: Aplicar FK `study_plans.owner_user_id → app_users.id` com exclusão restrita, `NOT NULL` após backfill e índices começando por owner para listagens/filtragem. Preservar o comportamento de integridade e histórico das tabelas existentes.

**Racional**: A FK impede planos órfãos; `ON DELETE RESTRICT` evita que remover uma conta apague todo o conteúdo de estudo e histórico. A ordem dos índices atende as consultas autenticadas sem índices duplicados em cada tabela filha.

## Referências

- Código atual: `backend/src/main/java/com/cursocron/infrastructure/config/security/AuthenticatedUserPrincipal.java`, `SecurityConfig.java`, `application/usecase/AuthService.java`.
- Modelo atual: `backend/src/main/resources/db/migration/V1__create_plans_and_topics.sql`, `V8__create_app_users_table.sql`, `backend/src/main/java/com/cursocron/infrastructure/persistence/entity/StudyPlanJpaEntity.java`.
- Spring Security MVC — argumentos de autenticação e `@AuthenticationPrincipal`: https://docs.spring.io/spring-security/reference/6.5/servlet/integrations/mvc.html
- Spring Data JPA — consultas owner-scoped e expressões de query: https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html
- Flyway — migrações versionadas: https://documentation.red-gate.com/fd/migrations-184127470.html
