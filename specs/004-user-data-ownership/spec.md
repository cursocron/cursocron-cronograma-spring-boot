# Especificação: Isolamento dos Dados por Usuário

**Feature Branch**: `004-user-data-ownership`  
**Status**: Draft  
**Input**: "modificar o banco para o cronograma se vincular ao usuário [...] Atualmente todos os usuários tem acesso a todos os dados das tabelas"

## Contexto

A aplicação já autentica usuários por sessão HTTP e persiste contas em `app_users`, mas os planos ainda não têm proprietário. Os endpoints de planos, tópicos, cronogramas, sessões, histórico e painel consultam dados sem filtrar pelo usuário autenticado. O objetivo é que cada conta veja e modifique somente seus próprios dados, mantendo a arquitetura hexagonal atual e preservando os registros existentes.

## User Stories

### US1 — Consultar e manter dados próprios (P1)

Como usuário autenticado, quero que meus planos, cronogramas, sessões, histórico e indicadores pertençam à minha conta, para que minha área de estudos seja privada e independente.

**Teste independente**: criar dados para duas contas autenticadas e comprovar que listagens e detalhes de cada conta retornam somente seus próprios dados.

### US2 — Impedir acesso cruzado por identificadores (P1)

Como usuário autenticado, quero que IDs de planos, tópicos, cronogramas e sessões pertencentes a outra conta não permitam leitura nem alteração, para que não seja possível contornar o isolamento chamando a API diretamente.

**Teste independente**: usar IDs válidos da conta A durante uma sessão da conta B; nenhuma resposta ou efeito colateral deve revelar ou modificar dados de A.

### US3 — Preservar dados durante a migração (P1)

Como usuário atual, quero manter os dados e o histórico já existentes após a atualização, sem duplicação e com um proprietário definido antes do isolamento ser ativado.

**Teste independente**: executar as migrações sobre um banco com usuário, plano, tópicos, sessões e logs legados; comprovar que o vínculo é preenchido, que os dados continuam íntegros e que os outros usuários não os obtêm.

## Requisitos Funcionais

- **FR-001**: Todo plano de estudos DEVE ter exatamente um proprietário existente em `app_users`.
- **FR-002**: O proprietário de um plano DEVE ser obtido da identidade autenticada na sessão; clientes NÃO DEVEM escolher nem alterar esse proprietário por corpo, parâmetro ou header.
- **FR-003**: Listas, detalhes, KPIs, histórico, calendário, painel diário e operações de escrita DEVEM limitar o acesso aos dados pertencentes ao usuário autenticado.
- **FR-004**: A autorização de tópicos, cronogramas, sessões e registros relacionados DEVE ser verificada pelo vínculo desses dados com um plano pertencente ao usuário, inclusive em operações que recebem apenas o ID do recurso filho.
- **FR-005**: Consultas sem sessão autenticada DEVEM continuar bloqueadas pela configuração de segurança existente; IDs alheios DEVEM ser tratados como recurso não encontrado, sem confirmar a existência ou proprietário.
- **FR-006**: Nenhum resumo, KPI, conflito de agenda, sugestão ou agregação global pode incorporar dados de outro usuário.
- **FR-007**: Uma nova migração versionada DEVE vincular os planos legados a uma conta proprietária explicitamente designada, preservar tópicos, cronogramas, sessões e histórico e tornar o vínculo obrigatório antes do corte para isolamento.
- **FR-008**: A exclusão ou desativação de uma conta NÃO DEVE apagar os dados ou histórico de seus planos por cascata; exclusão de usuário com planos vinculados deve ser bloqueada ou tratada por política explícita.
- **FR-009**: Os contratos canônicos do plano e as respostas atuais da API DEVEM permanecer sem campos de proprietário controlados pelo cliente.

## Casos de Borda

- Conta autenticada sem planos: listagens vazias e indicadores sem dados, sem exposição de registros legados.
- Usuário desabilitado ou sessão expirada: acesso negado pela autenticação atual.
- Um ID de recurso válido, mas pertencente a outro usuário: resposta indistinguível de recurso inexistente e nenhuma mutação.
- Um recurso filho aponta para plano diferente daquele indicado no caminho da requisição: rejeição sem mutação.
- Migração encontra planos legados sem usuário proprietário selecionado: interrompe com erro acionável, sem tornar registros acessíveis a todas as contas.
- Conta removida ou desativada: plano e histórico permanecem íntegros; a identidade não deve ser inferida do e-mail após autenticação.

## Critérios de Sucesso

- **SC-001**: 100% dos endpoints de domínio autenticados aplicam isolamento, incluindo recursos acessados diretamente por ID.
- **SC-002**: em testes de integração com duas contas, nenhuma conta lê, altera, exclui ou inclui nos KPIs os dados da outra.
- **SC-003**: nenhuma rota não autenticada de domínio retorna dados; o comportamento esperado é `401`.
- **SC-004**: a migração preserva todos os registros legados e associa cada plano a um proprietário, sem duplicar nem apagar histórico.
- **SC-005**: cadastro/login, sessão, CSRF, fluxos de uso e contratos públicos existentes continuam funcionando.

## Premissas e Limites

- O backend atualizado já possui Spring Security com sessão, `/api/v1/auth`, usuários em `app_users` e principal autenticado com UUID.
- `StudyPlan` é o agregado raiz dos dados de estudo. Os filhos podem herdar o proprietário pelo plano; não é necessário repetir uma coluna de usuário em cada tabela.
- Antes da migração de produção, será designada uma conta existente como proprietária do conjunto legado compartilhado. A migração não deve escolher silenciosamente a primeira conta nem replicar o histórico.
- Fora do escopo: compartilhamento colaborativo, múltiplas organizações/tenants, papéis administrativos, redesenho do login e isolamento por PostgreSQL Row-Level Security.

## Conformidade Constitucional

| Princípio | Verificação |
|-----------|-------------|
| I. Separação origem do plano × execução | O proprietário é metadado de acesso do agregado; não altera o contrato canônico nem acopla a execução à origem do plano. |
| II. Hierarquia Pareto 80/20 | Dados e KPIs continuam respeitando os blocos existentes; o filtro do proprietário não altera as regras Pareto. |
| III. Integridade do ciclo e resiliência | A migração preserva sessões e logs; exclusão de usuário não propaga remoção de histórico. |
| IV. Métricas determinísticas | Agregações permanecem derivadas do histórico, agora limitadas ao plano do proprietário autenticado. |
| V. MVP enxuto e mobile-first | Reutiliza login e API existentes, sem criar interface ou mecanismo multi-tenant especulativo. |
