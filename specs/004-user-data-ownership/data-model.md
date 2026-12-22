# Modelo de Dados: Isolamento por Proprietário

## AppUser (existente)

Tabela `app_users`, criada em V8. Contém `id: UUID`, `email`, `name`, `password_hash`, `enabled`, `created_at` e `updated_at`. A identidade da sessão é o UUID representado pelo principal autenticado; e-mail não é chave de ownership.

## StudyPlan (agregado raiz)

Tabela `study_plans`, criada em V1. Adicionar:

| Campo | Tipo | Obrigatório | Regra |
|---|---|---:|---|
| `owner_user_id` | UUID | Sim após V9 | FK para `app_users.id`; definido pelo servidor a partir da sessão; imutável por requests de usuário |

Relação: `AppUser (1) → (N) StudyPlan`. Um plano pertence a uma única conta. A exclusão do usuário é restrita enquanto existirem planos vinculados.

Índices propostos:

- `(owner_user_id, created_at DESC)` para listagens do usuário.
- `(owner_user_id, status, created_at DESC)` para filtros de status.

## Recursos subordinados

`StudyTopic`, `CyclicSchedule`, `ScheduledSession` e `StudyExecutionLog` não recebem coluna redundante de proprietário. Sua permissão decorre do plano raiz:

```text
AppUser → StudyPlan → StudyTopic
                   → CyclicSchedule → ScheduledSession
                                     → StudyExecutionLog
```

Para ler ou mutar qualquer filho, a operação deve comprovar que o plano associado tem `owner_user_id` igual ao usuário autenticado. Relações existentes de `plan_id`, `schedule_id`, `topic_id` e `scheduled_session_id` permanecem inalteradas.

## Validações e invariantes

1. `owner_user_id` referencia usuário existente e nunca é nulo após a migração.
2. Criação atribui owner no servidor; DTOs e `StudyPlanDraft` não expõem esse campo.
3. Ownership do plano não é transferível por endpoints regulares.
4. Consultas de dados e agregações incluem o filtro do proprietário, diretamente no plano ou via join.
5. IDs de filhos são sempre autorizados por relação com plano, não apenas por UUID existir.
6. Usuário desabilitado não obtém sessão autenticada; apagar usuário não remove planos/logs em cascata.

## Transição dos dados

```text
Plano legado sem proprietário
    └── V9: atribuição à conta legada aprovada
          └── FK + NOT NULL + índices
                └── leituras/escritas passam a filtrar pelo owner da sessão
```

A V9 deve preservar IDs e linhas de tópicos, cronogramas, sessões e logs. Se houver plano legado sem conta de destino configurada, interromper a migração antes de habilitar o esquema obrigatório. A conta proprietária deve ser uma linha válida de `app_users`.
