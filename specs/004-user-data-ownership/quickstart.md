# Quickstart de Validação: Isolamento de Dados por Usuário

## Pré-requisitos

- Java 25 e Maven disponíveis.
- Docker disponível para os testes PostgreSQL via Testcontainers.
- Node.js e dependências do frontend instaladas (`frontend/node_modules`).
- Para testar migração com dados legados: PostgreSQL de teste com o schema até V8 e uma conta proprietária legada escolhida explicitamente.

## Comandos

Na raiz do repositório:

```powershell
mvn -f backend\pom.xml test
npm --prefix frontend test
npm --prefix frontend run typecheck
```

Os testes backend devem usar PostgreSQL 16/Testcontainers, aplicar as migrações Flyway e validar o schema com Hibernate `ddl-auto=validate`.

## Cenários ponta a ponta

1. **Isolamento de listagem**: criar contas A e B; autenticar separadamente; criar plano para cada conta. `GET /api/v1/plans` de A retorna apenas o plano de A e vice-versa.
2. **Criação sem spoofing**: enviar um campo `ownerUserId` malicioso no payload de criação de A. O plano deve ficar com o UUID da sessão A, e o campo enviado não deve mudar o proprietário.
3. **Acesso direto por ID**: autenticar B e consultar/alterar/apagar plano, tópico, cronograma ou sessão da conta A. A API deve responder `404`, sem alterar nenhum registro.
4. **Dados derivados**: verificar `/api/v1/today`, KPIs, histórico, conflitos de calendário e agregações de A; nenhuma entidade da conta B pode ser incluída.
5. **Sem sessão**: chamar endpoints de domínio sem cookie de sessão; verificar `401` e ausência de payload de dados.
6. **Migração V9**: criar dados no schema até V8, definir a conta legada de destino e migrar. Confirmar que todos os planos receberam a FK, os IDs/contagens dos filhos e logs não mudaram e que nenhuma conta diferente consegue consultá-los.
7. **Falha segura de migração**: com planos legados e sem conta de destino, confirmar que a migração falha explicitamente sem liberar dados ou apagar histórico.

## Evidência esperada

- Teste de integração PostgreSQL cobrindo as rotas de planos, tópicos, cronogramas, sessões, hoje e histórico com duas identidades.
- Testes de unidade dos casos de uso para criação com owner confiável e negação de owner incompatível.
- Teste da migração V9 confirmando backfill, FK/`NOT NULL` e preservação do conteúdo legado.
- Testes atuais do frontend continuam passando; não há envio de `userId` pelo cliente porque a API usa sessão/cookies existente.


## Rollout da Migração V9 (`LEGACY_PLAN_OWNER_USER_ID`)

Quando houver planos legados em `study_plans` sem proprietário, defina a variável de ambiente `LEGACY_PLAN_OWNER_USER_ID` com o UUID de uma conta existente em `app_users` antes de iniciar a aplicação:

```bash
export LEGACY_PLAN_OWNER_USER_ID="<uuid-do-usuario-em-app_users>"
```

Se existirem planos legados e `LEGACY_PLAN_OWNER_USER_ID` estiver ausente ou não corresponder a uma linha de `app_users`, a migração `V9__assign_study_plans_to_users.sql` falhará explicitamente antes de aplicar `NOT NULL`.
