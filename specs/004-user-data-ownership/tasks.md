---
description: "Task list for user data ownership and isolation"
---

# Tasks: Isolamento dos Dados por Usuário

**Input**: Design documents from `specs/004-user-data-ownership/`

**Prerequisites**: `plan.md`, `spec.md`, `research.md`, `data-model.md`, `contracts/ownership-api.md`, `quickstart.md`

**Tests**: Incluídos porque a especificação define cenários independentes e critérios de sucesso que exigem validação com duas contas e migração PostgreSQL.

**Organization**: As três histórias são P1. A sequência abaixo respeita as dependências de implantação: migração preservadora primeiro, depois acesso próprio e autorização por ID.

## Phase 1: Setup

**Purpose**: O projeto Spring Boot, o banco Flyway, a autenticação por sessão e a infraestrutura de testes PostgreSQL já existem; não há inicialização adicional necessária.

---

## Phase 2: Foundational

**Purpose**: Disponibilizar a identidade confiável da sessão e o campo de propriedade compartilhado antes das histórias.

- [X] T001 [P] Criar a porta `CurrentUserIdProvider` em `backend/src/main/java/com/cursocron/application/port/CurrentUserIdProvider.java`, expondo o UUID do usuário autenticado sem dependência de Spring Security.
- [X] T002 Implementar `AuthenticatedUserIdProvider` em `backend/src/main/java/com/cursocron/infrastructure/config/security/AuthenticatedUserIdProvider.java`, lendo o UUID de `AuthenticatedUserPrincipal` em `backend/src/main/java/com/cursocron/infrastructure/config/security/AuthenticatedUserPrincipal.java` e falhando explicitamente quando não houver principal autenticado.
- [X] T003 [P] Adicionar o proprietário ao domínio e à persistência em `backend/src/main/java/com/cursocron/domain/model/StudyPlan.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/entity/StudyPlanJpaEntity.java` e `backend/src/main/java/com/cursocron/infrastructure/persistence/mapper/StudyPlanPersistenceMapper.java`; implementar `StudyPlan.owner_user_id` conforme `specs/004-user-data-ownership/data-model.md` (FK obrigatória após migração, UUID, sem exposição em DTOs ou `StudyPlanDraft`).

**Checkpoint**: A identidade da sessão pode ser consumida pela aplicação e o agregado StudyPlan representa seu proprietário.

---

## Phase 3: User Story 3 — Preservar dados durante a migração (Priority: P1)

**Goal**: Atribuir os planos existentes a uma conta designada sem perder nem duplicar planos, tópicos, cronogramas, sessões ou histórico.

**Independent Test**: Migrar um banco legado com dados até V8; verificar proprietário, FK, obrigatoriedade e preservação de IDs e contagens. Com planos legados e sem proprietário configurado, a migração deve falhar explicitamente.

### Tests for User Story 3

- [X] T004 [US3] Criar `backend/src/test/java/com/cursocron/integration/V9OwnershipMigrationIntegrationTest.java` seguindo o padrão de `backend/src/test/java/com/cursocron/integration/V4MigrationIntegrationTest.java`; validar backfill para a conta explicitamente indicada, preservação dos registros legados e falha explícita quando houver planos sem UUID de proprietário configurado.

### Implementation for User Story 3

- [X] T005 [US3] Criar `backend/src/main/resources/db/migration/V9__assign_study_plans_to_users.sql` e configurar o placeholder Flyway `legacy-owner-user-id` em `backend/src/main/resources/application.yml`, alimentado pela variável de ambiente `LEGACY_PLAN_OWNER_USER_ID`; quando existirem planos sem proprietário, interromper a migração se o UUID estiver ausente ou não identificar uma linha de `app_users`, preencher os planos legados e aplicar FK restritiva, `NOT NULL` e índices por proprietário/data e proprietário/status/data, sem alterar linhas filhas.

**Checkpoint**: A migração V9 preserva os dados e só habilita ownership obrigatório depois de uma atribuição explícita e válida.

---

## Phase 4: User Story 1 — Consultar e manter dados próprios (Priority: P1)

**Goal**: Fazer com que planos, indicadores, histórico e painel diário representem somente os dados da conta autenticada; atribuir o proprietário no servidor ao criar planos.

**Independent Test**: Criar dados para duas contas autenticadas e confirmar que cada uma lista e consulta somente os próprios planos, KPIs, histórico e painel diário. Confirmar que a criação usa o UUID da sessão e não expõe nem aceita propriedade controlada pelo cliente.

### Tests for User Story 1

- [X] T006 [P] [US1] Criar `backend/src/test/java/com/cursocron/integration/PlanOwnershipIntegrationTest.java` com duas contas autenticadas; verificar listagem e detalhe de planos, criação com proprietário da sessão apesar de campo adulterado no payload, respostas sem campo de proprietário, KPIs, `/api/v1/today` e histórico isolados por conta.

### Implementation for User Story 1

- [X] T007 [US1] Tornar listagem e busca de planos owner-scoped em `backend/src/main/java/com/cursocron/application/port/StudyPlanRepositoryPort.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/StudyPlanSpringDataRepository.java` e `backend/src/main/java/com/cursocron/infrastructure/persistence/adapter/StudyPlanRepositoryAdapter.java`, incluindo consultas por ID que retornem somente planos do proprietário informado.
- [X] T008 [US1] Propagar o UUID do proprietário em `backend/src/main/java/com/cursocron/application/usecase/StudyPlanManagementService.java` e `backend/src/main/java/com/cursocron/application/usecase/DefaultPlanIngestionService.java`; atribuir a propriedade somente no servidor na criação e exigir escopo do proprietário em listagem, detalhe e alterações do plano.
- [X] T009 [US1] Obter o UUID da sessão e propagá-lo nas rotas de planos, KPIs, histórico e painel em `backend/src/main/java/com/cursocron/interfaces/rest/PlanController.java`, `backend/src/main/java/com/cursocron/interfaces/rest/HistoryController.java`, `backend/src/main/java/com/cursocron/interfaces/rest/TodayController.java`, `backend/src/main/java/com/cursocron/application/usecase/PlanKpiQueryService.java` e `backend/src/main/java/com/cursocron/application/usecase/TodayDashboardService.java`; limitar consultas, agregações, calendário e conflitos ao proprietário sem alterar os contratos de resposta.

**Checkpoint**: Planos e todas as visões derivadas de um usuário autenticado não incluem dados de outras contas.

---

## Phase 5: User Story 2 — Impedir acesso cruzado por identificadores (Priority: P1)

**Goal**: Impedir leitura ou mutação de planos e recursos filhos de outra conta mesmo quando a requisição contém IDs válidos conhecidos.

**Independent Test**: Autenticar a conta B e usar IDs válidos da conta A nas rotas de plano, tópico, cronograma e sessão; todas as operações devem responder como recurso inexistente (`404`) e não produzir efeitos colaterais.

### Tests for User Story 2

- [X] T010 [P] [US2] Criar `backend/src/test/java/com/cursocron/integration/OwnershipAuthorizationIntegrationTest.java` com duas sessões; tentar ler e alterar planos, tópicos, cronogramas e sessões da outra conta, confirmar `404` indistinguível de ID inexistente e verificar que nenhuma mutação, execução, reagendamento ou log foi produzido.

### Implementation for User Story 2

- [X] T011 [US2] Adicionar consultas por proprietário do plano aos recursos filhos em `backend/src/main/java/com/cursocron/application/port/StudyTopicRepositoryPort.java`, `backend/src/main/java/com/cursocron/application/port/CyclicScheduleRepositoryPort.java`, `backend/src/main/java/com/cursocron/application/port/ScheduledSessionRepositoryPort.java`, `backend/src/main/java/com/cursocron/application/port/StudyExecutionLogRepositoryPort.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/StudyTopicSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/CyclicScheduleSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/ScheduledSessionSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/StudyExecutionLogSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/ScheduleDaySlotSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/repository/ScheduleCalendarExceptionSpringDataRepository.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/adapter/StudyTopicRepositoryAdapter.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/adapter/CyclicScheduleRepositoryAdapter.java`, `backend/src/main/java/com/cursocron/infrastructure/persistence/adapter/ScheduledSessionRepositoryAdapter.java` e `backend/src/main/java/com/cursocron/infrastructure/persistence/adapter/StudyExecutionLogRepositoryAdapter.java`; usar join/exists pelo plano proprietário em buscas, filtros e agregações de filhos.
- [X] T012 [US2] Exigir proprietário autenticado e validar o vínculo com o plano antes de qualquer efeito colateral em `backend/src/main/java/com/cursocron/application/usecase/StudyTopicManagementService.java`, `backend/src/main/java/com/cursocron/application/usecase/CyclicScheduleManagementService.java` e `backend/src/main/java/com/cursocron/application/usecase/SessionExecutionService.java`; cobrir leitura, escrita, arquivamento, execução, reagendamento, conflitos e recursos filhos identificados somente por ID.
- [X] T013 [US2] Propagar a identidade autenticada nas rotas de tópicos, cronogramas e sessões em `backend/src/main/java/com/cursocron/interfaces/rest/TopicController.java`, `backend/src/main/java/com/cursocron/interfaces/rest/ScheduleController.java` e `backend/src/main/java/com/cursocron/interfaces/rest/SessionController.java`; converter recurso fora do escopo em `404` indistinguível de inexistente e manter `401` para chamadas sem sessão, sem alterar rotas de autenticação/registro.

**Checkpoint**: Nenhuma rota de recurso filho permite acesso cruzado por ID ou produz efeitos colaterais para um proprietário diferente.

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: Confirmar os critérios da feature e atualizar a orientação operacional da migração.

- [X] T014 Atualizar `specs/004-user-data-ownership/quickstart.md` com a configuração de `LEGACY_PLAN_OWNER_USER_ID` para rollout e executar os comandos de validação documentados para backend, frontend e typecheck, corrigindo falhas introduzidas pelas mudanças.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: Nenhuma inicialização pendente.
- **Foundational (Phase 2)**: T001 e T003 são independentes; T002 depende de T001. Todas as histórias dependem da identidade e do modelo de propriedade.
- **User Story 3 (Phase 3)**: Depende da Phase 2; deve completar a migração antes de ativar o código owner-scoped.
- **User Story 1 (Phase 4)**: Depende da Phase 2 e da migração T005.
- **User Story 2 (Phase 5)**: Depende da Phase 2 e da migração T005. Pode ser implementada em paralelo com US1 após T005, pois seus repositórios e rotas de filhos são distintos das rotas de planos de US1.
- **Polish (Phase 6)**: Depende de US1, US2 e US3.

### User Story Dependencies

- **US3 (P1)**: Primeiro passo funcional após a fundação; migra e preserva os registros existentes.
- **US1 (P1)**: Depende de US3 para que todos os planos tenham proprietário antes de consultas owner-scoped.
- **US2 (P1)**: Depende de US3 pela mesma razão; não depende da conclusão funcional de US1 e pode avançar em paralelo após T005.

### Within Each User Story

- Os testes de integração são escritos antes das tarefas de implementação da história.
- Migração e backfill precedem a ativação das consultas owner-scoped.
- Consultas de repositório precedem a propagação do proprietário por serviços e controllers.
- A validação de ownership dos filhos ocorre antes de alterações, execuções ou reagendamentos.

### Parallel Opportunities

- Na Phase 2, T001 e T003 podem ser executadas em paralelo; T002 depende de T001.
- Após T005, os trabalhos de US1 e US2 podem avançar em paralelo: US1 altera fluxos de planos e visões; US2 altera repositórios e rotas de tópicos, cronogramas e sessões.
- T006 e T010 são arquivos de teste distintos; podem ser preparados em paralelo depois da fundação e da migração.

---

## Parallel Example: User Story 1

```text
Após T005, o teste T006 pode ser desenvolvido em paralelo com a preparação do teste T010 de US2.
Dentro de US1, implementar T007 antes de T008; T009 depende das assinaturas owner-scoped definidas em T007 e T008.
```

## Parallel Example: User Story 2

```text
Após T005, T010 pode ser desenvolvido em paralelo com T006 de US1.
Dentro de US2, concluir T011 antes de T012; propagar a identidade em T013 após os serviços aceitarem o proprietário.
```

---

## Implementation Strategy

### MVP

Como todas as histórias são P1 e a migração sozinha não ativa isolamento, o MVP seguro inclui T001–T013: migração preservadora, operações owner-scoped e rejeição de acesso cruzado por ID. Não publicar somente a V9 sem concluir também US1 e US2.

### Incremental Delivery

1. Concluir identidade e modelo (Phase 2).
2. Validar e aplicar a V9 com a conta legada explicitamente designada (US3).
3. Implementar e validar planos, KPIs, histórico e painel isolados (US1).
4. Implementar e validar proteção contra acesso direto aos recursos filhos (US2).
5. Executar os comandos de regressão e atualizar o quickstart (Phase 6).

---

## Notes

- `[P]` identifica tarefas executáveis em paralelo sem dependência de tarefas incompletas em arquivos compartilhados.
- `[USn]` relaciona cada tarefa de história à história correspondente em `spec.md`.
- IDs alheios e inexistentes devem ter respostas indistinguíveis; nenhuma identidade de proprietário deve entrar nos contratos públicos.
- `LEGACY_PLAN_OWNER_USER_ID` deve ser fornecido deliberadamente no rollout quando existirem planos legados; não inferir automaticamente a conta proprietária.
