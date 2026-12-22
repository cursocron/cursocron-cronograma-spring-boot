# Plano de Implementação: Isolamento dos Dados por Usuário

**Branch**: `004-user-data-ownership` | **Date**: 2026-12-22 | **Spec**: [spec.md](./spec.md)  
**Input**: Requisito de vincular cronogramas e dados persistidos à conta autenticada.

## Summary

Aplicar propriedade por usuário no agregado raiz `StudyPlan` e exigir autorização owner-scoped em todos os casos de uso que leem ou alteram planos e recursos filhos. Reutilizar a autenticação de sessão já existente: a identidade será obtida do principal autenticado no limite HTTP por uma porta da aplicação, nunca de dados enviados pelo cliente. Uma migração Flyway posterior à `V8` adicionará a FK do proprietário, fará backfill legado para uma conta explicitamente selecionada e tornará o campo obrigatório. Tópicos, cronogramas, sessões, logs, KPIs e painéis serão isolados pelo plano proprietário, sem duplicar `user_id` nas tabelas filhas.

## Technical Context

**Language/Version**: Java 25; TypeScript 5.8  
**Primary Dependencies**: Spring Boot 4.2.1, Spring Security (sessão HTTP + CSRF), Spring Data JPA, Flyway; Next.js 15, React 19, Vitest  
**Storage**: PostgreSQL 16; migrações Flyway atuais V1–V8; adicionar V9 para ownership  
**Testing**: JUnit 5, Spring Boot Test, MockMvc e Testcontainers/PostgreSQL; Vitest e testes frontend existentes  
**Target Platform**: API REST Spring Boot e aplicação web Next.js com sessão por cookie  
**Project Type**: Web application full-stack (`backend/` + `frontend/`)  
**Performance Goals**: Preservar a latência atual dos endpoints; índices por proprietário e data/status para as novas consultas de planos. Sem novo SLO numérico.  
**Constraints**: Não confiar em IDs de usuário do cliente; preservar histórico e sessões existentes; consultas de recursos filhos precisam provar propriedade pelo plano; manter CSRF e cookies de sessão.  
**Scale/Scope**: Contas individuais; um proprietário por plano; todos os recursos de estudo associados a um plano herdam seu escopo de acesso.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Princípio | Pré-pesquisa | Pós-design | Evidência |
|-----------|--------------|------------|-----------|
| I. Separação origem do plano × execução | PASS | PASS | `ownerUserId` é metadado de propriedade de `StudyPlan`; não entra em `StudyPlanDraft` nem muda o contrato canônico. |
| II. Hierarquia Pareto 80/20 | PASS | PASS | Apenas filtra por proprietário; blocos, prioridades e ordenação dos tópicos permanecem inalterados. |
| III. Integridade do ciclo e resiliência | PASS | PASS | Migração não altera sessões/logs; FK do usuário não usa cascade delete; histórico segue protegido pelas regras existentes. |
| IV. Métricas determinísticas | PASS | PASS | KPIs continuam derivados dos logs, restritos ao plano pertencente ao usuário da sessão. |
| V. MVP enxuto e mobile-first | PASS | PASS | Reutiliza autenticação e UI existentes; não introduz compartilhamento, papéis, RLS ou fluxo visual novo. |

**Resultado do gate**: PASS. A funcionalidade atende ao modelo atual de uso individual e não exige mudança constitucional.

## Project Structure

### Documentação desta feature

```text
specs/004-user-data-ownership/
├── spec.md
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
└── contracts/
    └── ownership-api.md
```

### Áreas de código previstas

```text
backend/src/main/resources/db/migration/
└── V9__assign_study_plans_to_users.sql

backend/src/main/java/com/cursocron/
├── application/port/
│   ├── CurrentUserIdProvider.java                 # porta de identidade autenticada
│   ├── StudyPlanRepositoryPort.java               # consultas owner-scoped
│   ├── StudyTopicRepositoryPort.java              # validar plano proprietário
│   ├── CyclicScheduleRepositoryPort.java          # filtrar por plano proprietário
│   ├── ScheduledSessionRepositoryPort.java        # filtrar por plano proprietário
│   └── StudyExecutionLogRepositoryPort.java       # histórico/agregações owner-scoped
├── application/usecase/
│   ├── DefaultPlanIngestionService.java           # atribuir owner no servidor
│   ├── StudyPlanManagementService.java            # listar/consultar/alterar por owner
│   ├── StudyTopicManagementService.java           # validar ownership por plano
│   ├── CyclicScheduleManagementService.java       # validar ownership de plano/schedule
│   ├── SessionExecutionService.java               # validar ownership de sessão
│   ├── PlanKpiQueryService.java                   # limitar agregações
│   └── TodayDashboardService.java                 # limitar calendário/painel
├── domain/model/StudyPlan.java                    # ownerUserId obrigatório
├── infrastructure/config/security/                # adaptar principal existente à porta
├── infrastructure/persistence/
│   ├── entity/StudyPlanJpaEntity.java             # coluna owner_user_id
│   ├── mapper/StudyPlanPersistenceMapper.java
│   └── repository/                                # métodos owner-scoped e joins por plano
└── interfaces/rest/                               # propagar identidade para casos de uso

backend/src/test/java/com/cursocron/
├── application/usecase/                            # ownership e rejeição de IDs alheios
├── integration/                                    # testes com duas sessões/contas e migração V9
└── contract/                                       # manter fronteiras arquiteturais
```

**Structure Decision**: Manter o monólito Spring Boot hexagonal atual. `StudyPlan` é o único agregado de domínio que persiste o proprietário; os adaptadores de persistência consultam dados filhos através de `plan_id` e da propriedade desse plano. O frontend já envia cookies de sessão e CSRF em [client.ts](../../frontend/src/lib/api/client.ts), portanto a interface não enviará `userId`.

## Sequência de Implementação

1. **Migração e rollout**: criar a V9 sem reescrever V1–V8; adicionar `study_plans.owner_user_id` inicialmente anulável e FK para `app_users`; exigir identificador da conta legada quando houver planos antigos; preencher todos os planos legados com essa conta; validar ausência de nulos e então aplicar `NOT NULL` e índices (`owner_user_id, created_at` e `owner_user_id, status, created_at`). Usar restrição contra exclusão de usuários proprietários.
2. **Modelo e identidade**: adicionar `ownerUserId` a `StudyPlan` e `StudyPlanJpaEntity`/mapper, sem adicioná-lo a `StudyPlanDraft`. Introduzir `CurrentUserIdProvider` na camada application e uma implementação de infraestrutura que lê o UUID do `AuthenticatedUserPrincipal`; não usar e-mail, body, query parameter nem header como autoridade de propriedade.
3. **Repositórios**: adicionar consultas `findByIdAndOwnerId`/equivalentes para plano, e consultas com join/exists pelo plano proprietário para tópico, cronograma, sessão e histórico. Substituir operações globais por owner-scoped; cobrir filtros de status, datas, métricas, conflitos e resumos.
4. **Casos de uso e endpoints**: propagar o UUID autenticado em todas as operações de planos, tópicos, cronogramas, sessões, `/today` e histórico. Criar plano com owner definido pelo servidor; validar o owner antes de qualquer efeito colateral em recursos identificados somente pelo ID. Retornar `404` para IDs de outro owner, sem revelar existência.
5. **Validação**: testes de unidade de casos de uso; testes de integração PostgreSQL com duas contas e cobertura de leitura/escrita por todas as famílias de recursos; teste de migração com dados legados e históricos; rodar testes backend/frontend e typecheck.

## Complexity Tracking

Nenhuma violação constitucional identificada.
