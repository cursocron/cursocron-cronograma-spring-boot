# Plano de implementação de autenticação e autorização

## Objetivo

Este guia descreve uma implementação incremental de autenticação e autorização para o CursoCron, usando Spring Security e PostgreSQL. A ideia é você implementar cada etapa, entender o papel de cada componente e validar o resultado antes de avançar.

O plano foi preparado para a estrutura observada no repositório:

- Backend Java 25 e Spring Boot 3.5.7, configurados em `backend\pom.xml`.
- PostgreSQL com migrations Flyway e Hibernate em modo `ddl-auto: validate`.
- API REST em `/api/v1`.
- Frontend Next.js que encaminha `/api/v1/*` ao backend por rewrite em `frontend\next.config.ts`.
- Planos de estudo ainda sem proprietário; `study_plans` não possui `user_id`.
- As consultas atuais de planos não filtram por usuário.

As referências usam a documentação do Spring Security 6.5, a linha correspondente ao Spring Boot 3.5.x. Confirme a versão efetiva gerenciada pelo Spring Boot antes de copiar exemplos.

## Decisões recomendadas

1. **Autenticação por sessão HTTP**, mantida pelo Spring Security. Para o frontend atual, que acessa a API pela mesma origem através do proxy do Next.js, é uma solução direta.
2. **Autorização por propriedade dos dados**: uma pessoa autenticada só pode acessar planos que pertencem a ela. Esse é o controle prioritário enquanto não existem administradores.
3. **Spring Security para os mecanismos de segurança**: use `SecurityFilterChain`, `AuthenticationManager`, `UserDetailsService`, `PasswordEncoder` e suporte a sessão/CSRF. Não implemente filtros, criptografia de senhas ou gerenciamento de sessão do zero.
4. **Sem Keycloak neste primeiro momento**. Ele pode ser integrado depois se houver necessidade de SSO, login social, MFA ou identidade centralizada. Mesmo com Keycloak, a regra de qual usuário é dono de um plano continua sendo da aplicação.
5. **Não usar JWT apenas por ser uma API REST**. Tokens trazem responsabilidades adicionais de emissão, validação, expiração, renovação e revogação. Reavalie essa escolha se surgirem clientes externos, como um aplicativo mobile independente.

## Como percorrer o plano

- Execute as etapas na ordem. A segurança de dados depende de existir uma identidade e de os dados já terem proprietário.
- Depois de cada etapa, rode os testes correspondentes e confira os critérios de aceite.
- Mantenha o pacote `domain` independente de Spring e JPA, seguindo a fronteira arquitetural existente.
- Crie migrations Flyway para alterações no banco; não use Hibernate para modificar o schema.
- Não torne endpoints privados enquanto não houver uma conta de teste e um fluxo de login funcional.

---

## Etapa 0 — Registrar o comportamento atual

### O que fazer

1. Rode a suíte atual do backend e registre o resultado como baseline.
2. Liste os endpoints que devem continuar públicos:
   - cadastro;
   - login;
   - endpoint para obter/renovar o token CSRF, caso usado pelo frontend;
   - health check sem detalhes.
3. Liste os endpoints de negócio que devem exigir autenticação. Por padrão, tudo em `/api/v1/**` deve ser protegido, exceto os endpoints públicos definidos explicitamente.
4. Decida como tratar os dados que já existem no banco antes de adicionar a obrigatoriedade de proprietário:
   - em ambiente descartável, pode-se recriar os dados de desenvolvimento;
   - se os dados precisarem ser preservados, defina explicitamente a conta a que serão associados.

### Por que esta etapa importa

Uma migration que adiciona `user_id NOT NULL` falha ou associa dados incorretamente se não houver uma estratégia para as linhas preexistentes.

### Critério de aceite

- A suíte existente passa antes das alterações.
- Há uma decisão registrada para os dados existentes e para os endpoints públicos.

---

## Etapa 1 — Adicionar as dependências necessárias

### O que fazer

1. Adicione `spring-boot-starter-security` em `backend\pom.xml`, sem fixar manualmente a versão: deixe o Spring Boot dependency management selecionar a versão compatível.
2. Adicione `spring-security-test` com escopo `test`.
3. Mantenha as dependências atuais de JPA, PostgreSQL, Flyway e Spring Boot Test.
4. Compile e rode os testes. Ao adicionar Spring Security, o comportamento padrão passa a proteger requisições; isso é esperado, mas será ajustado na etapa de configuração.

### O que estudar

- O starter integra o filtro de segurança do Spring com a aplicação web.
- A autenticação e a autorização acontecem antes de o controller receber a requisição.
- `spring-security-test` fornece ferramentas para testar usuários autenticados e requisições com CSRF sem depender de um login real em cada teste.

### Critério de aceite

- O Maven resolve as dependências gerenciadas pelo Spring Boot.
- A aplicação compila e os testes ainda podem ser executados.

---

## Etapa 2 — Criar o modelo persistente de usuário

### O que fazer

1. Crie uma migration Flyway seguinte a última migration existente.
2. Crie uma tabela com nome não reservado, por exemplo `app_users`, contendo:
   - `id UUID PRIMARY KEY`;
   - `email` normalizado, obrigatório e único;
   - `password_hash VARCHAR(255) NOT NULL`;
   - `enabled BOOLEAN NOT NULL`;
   - `created_at` e `updated_at` com timezone.
3. Garanta no banco a unicidade do e-mail sem diferenciar maiúsculas de minúsculas. Uma alternativa é persistir o e-mail sempre em minúsculas e criar a constraint/índice correspondente.
4. Crie a entidade JPA e o repositório de usuário na camada de infraestrutura, não no domínio puro.
5. Implemente a normalização do e-mail em um único ponto da aplicação, tanto no cadastro quanto na busca para login.
6. Rode a aplicação com `ddl-auto: validate` para confirmar que a entidade e a migration correspondem.

### Regras importantes

- Nunca persista a senha recebida pelo endpoint.
- Nunca devolva `password_hash` em DTOs ou respostas de API.
- Não aceite autoridade, papel ou estado administrativo no DTO público de cadastro.
- UUID dificulta enumeração, mas não substitui autorização.

### Critério de aceite

- A migration é aplicada pelo Flyway.
- Um e-mail duplicado é rejeitado também quando muda apenas a caixa.
- A entidade JPA corresponde ao schema validado pelo Hibernate.

---

## Etapa 3 — Implementar cadastro e armazenamento seguro de senha

### O que fazer

1. Declare um bean `PasswordEncoder`. Prefira o encoder delegador do Spring, para manter o identificador do algoritmo junto ao hash e permitir migrações futuras de algoritmo.
2. Crie um caso de uso/serviço de cadastro que:
   - valide os campos;
   - normalize o e-mail;
   - verifique duplicidade;
   - codifique a senha com `PasswordEncoder.encode`;
   - grave somente o hash;
   - atribua o estado inicial e a autoridade inicial no servidor.
3. Crie o DTO de cadastro sem propriedades como `role`, `authorities`, `isAdmin` ou `enabled`.
4. Retorne um DTO de usuário público contendo apenas os dados que o frontend precisa.
5. Trate a constraint de unicidade para responder com erro adequado, sem expor SQL ou detalhes internos.

### O que estudar

O Spring Security define `PasswordEncoder` para codificar e verificar senhas. O hash não é descriptografado no login: o encoder compara a senha submetida ao hash persistido. O `DelegatingPasswordEncoder` usa um formato com identificador, como `{bcrypt}...`, facilitando evolução do algoritmo.

### Critério de aceite

- O cadastro persiste um hash, nunca a senha original.
- `PasswordEncoder.matches` reconhece a senha correta e rejeita a incorreta.
- O cadastro duplicado não cria uma segunda conta.

---

## Etapa 4 — Ligar o usuário do banco ao processo de autenticação

### O que fazer

1. Implemente `UserDetailsService` usando o repositório JPA de usuários.
2. Para um e-mail conhecido, converta o registro persistido para o `UserDetails` exigido pelo Spring Security.
3. Inclua no `UserDetails` o identificador interno do usuário, o hash da senha, o estado da conta e as authorities.
4. Use `DaoAuthenticationProvider` com esse `UserDetailsService` e o `PasswordEncoder`.
5. Deixe a verificação de credenciais para `AuthenticationManager`; não compare hashes manualmente no controller.
6. Responda com erro genérico para credenciais inválidas. Não informe se o e-mail existe, se a senha está errada ou se a conta está desabilitada.

### Sobre papéis neste MVP

Como ainda não existem administradores, comece com uma única autoridade, `ROLE_USER`. Pode ser uma autoridade atribuída pelo código para todas as contas, sem criar um sistema completo de papéis agora. Quando houver uma função administrativa real, modele e migre os papéis com uma necessidade concreta.

### Critério de aceite

- Usuário ativo com senha correta autentica.
- Senha incorreta, e-mail inexistente e conta desabilitada não autenticam.
- Nenhum endpoint público permite a uma pessoa conceder a si mesma `ROLE_ADMIN`.

---

## Etapa 5 — Configurar a cadeia de filtros e as regras HTTP

### O que fazer

1. Crie uma classe de configuração de segurança na infraestrutura, por exemplo `infrastructure\config\SecurityConfig`.
2. Configure um bean `SecurityFilterChain`.
3. Defina as regras em ordem específica:
   - permita somente os endpoints públicos definidos na etapa 0;
   - exija autenticação para as demais rotas da API;
   - não crie uma regra permissiva geral para facilitar testes.
4. Use `authorizeHttpRequests`, não a API antiga `authorizeRequests`.
5. Configure gerenciamento de sessão e logout pelo Spring Security.
6. Não desabilite CSRF para endpoints autenticados por cookie.
7. Mantenha as regras de autorização de negócio próximas aos casos de uso/serviços ou consultas de repositório, porque a autenticação HTTP só confirma quem é a pessoa; ela não confirma que o plano pertence a ela.

### Esboco para orientar o estudo

Este esboço mostra a forma da configuração, não é uma classe pronta para copiar. Ajuste rotas e comportamento ao contrato JSON do CursoCron:

```java
@Bean
SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
    http
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(
                "/api/v1/auth/register",
                "/api/v1/auth/login",
                "/api/v1/auth/csrf",
                "/actuator/health"
            ).permitAll()
            .anyRequest().authenticated()
        );

    return http.build();
}
```

Uma API com login JSON normalmente precisa de tratamento de sucesso e falha que retorne JSON, em vez de redirecionamentos HTML. Estude como integrar `AuthenticationManager` e persistir o `SecurityContext` na sessão antes de implementar um controller de login manual. Não basta autenticar no `SecurityContextHolder` durante a requisição e presumir que a autenticação sobreviverá à próxima chamada.

### Critério de aceite

- Requisição anônima a uma rota de negócio é recusada.
- Cadastro e login continuam acessíveis anonimamente.
- O login não cria uma sessão reutilizável antes da autenticação.
- A configuração não desliga CSRF para facilitar o fluxo do frontend.

---

## Etapa 6 — Implementar sessão, login, logout e identidade atual

### Endpoints sugeridos

| Endpoint                     | Acesso                      | Responsabilidade                                         |
| ---------------------------- | --------------------------- | -------------------------------------------------------- |
| `POST /api/v1/auth/register` | Público                     | Criar a conta                                            |
| `POST /api/v1/auth/login`    | Público, sujeito a CSRF     | Autenticar e estabelecer sessão                          |
| `POST /api/v1/auth/logout`   | Autenticado, sujeito a CSRF | Invalidar sessão                                         |
| `GET /api/v1/auth/me`        | Autenticado                 | Retornar identidade pública atual                        |
| `GET /api/v1/auth/csrf`      | Público                     | Entregar/renovar token CSRF, se o frontend precisar dele |

### O que fazer

1. Implemente o login usando os componentes do Spring Security, com uma resposta JSON apropriada para sucesso e falha.
2. Garanta que a autenticação fique persistida na sessão entre requisições. Para autenticação iniciada manualmente em código, siga a documentação de persistência do `SecurityContext` e salve o contexto no repositório de sessão configurado.
3. Use a proteção contra session fixation do Spring Security. A documentação recomenda estratégias de troca ou criação de sessão no momento da autenticação.
4. No logout, invalide a sessão e remova o cookie de sessão.
5. No endpoint `/me`, retorne somente campos públicos: por exemplo, `id` e `email`.
6. Não retorne senha ou hash nem mesmo no endpoint de desenvolvimento.

### Persistência da sessão

Para desenvolvimento e uma única instância, a sessão padrão pode atender. Se a aplicação passar a rodar em múltiplas instâncias ou precisar manter sessões durante reinícios, avalie Spring Session com JDBC (PostgreSQL) ou Redis. A sessão não deve ser implementada com uma tabela caseira de tokens.

### Critério de aceite

- Depois do login, uma segunda requisição com o cookie de sessão é reconhecida como autenticada.
- Depois do logout, o mesmo cookie não permite continuar autenticado.
- A autenticação continua correta após a proteção de session fixation.

---

## Etapa 7 — Integrar CSRF no frontend Next.js

### Por que isso é necessário

O cookie de sessão é enviado automaticamente pelo navegador. Isso é conveniente para a aplicação, mas exige proteção contra CSRF nas operações que alteram estado.

### O que fazer

1. Mantenha o frontend chamando `/api/v1` pela mesma origem, usando o rewrite existente em `frontend\next.config.ts`.
2. Configure a integração SPA de CSRF do Spring Security. A documentação descreve `CookieCsrfTokenRepository` e um `CsrfTokenRequestHandler` apropriado para SPA; não remova o handler recomendado copiando apenas metade do exemplo.
3. Disponibilize ao frontend um token CSRF. O cookie de CSRF pode ser legível pelo JavaScript quando essa estratégia for escolhida; **o cookie de sessão deve continuar `HttpOnly`**.
4. Atualize o cliente de API em `frontend\src\lib\api\client.ts` para enviar o token no header configurado pelo backend em requisições mutáveis (`POST`, `PUT`, `PATCH`, `DELETE`).
5. Obtenha um token novo depois do login e depois do logout quando a configuração do Spring limpar o token antigo.
6. Mantenha as origens CORS explicitas se houver chamadas cross-origin no futuro. Não use `*` com credenciais.

### Critério de aceite

- Uma requisição mutável sem token CSRF é recusada.
- A mesma requisição com token válido funciona.
- O frontend consegue obter e atualizar o token sem ler o cookie de sessão.
- Os testes cobrem token ausente, inválido e válido.

---

## Etapa 8 — Associar planos ao usuário e aplicar autorização por propriedade

### Migration e persistência

1. Crie uma nova migration para adicionar `user_id` a `study_plans`.
2. Crie a chave estrangeira para `app_users(id)` e índice para consultas por usuário e data de criação.
3. Aplique a estratégia aprovada na etapa 0 para os planos existentes.
4. Depois do backfill, torne `user_id` obrigatório.
5. Atualize a entidade JPA e o mapper da persistência; mantenha o modelo de domínio puro.

### Repositórios e casos de uso

1. Adicione consultas como “listar planos por usuário” e “buscar plano por id e usuário”.
2. Obtenha o ID do usuário autenticado a partir do principal do Spring Security, através de um adaptador/serviço de aplicação adequado.
3. Passe o ID do usuário aos casos de uso para listar, ler, atualizar, arquivar e excluir planos.
4. Ao ler um plano por UUID, filtre pela propriedade no banco; não carregue qualquer plano e espere o frontend decidir se deve mostra-lo.
5. Para tópicos, cronogramas, sessões e histórico, autorize cada operação pela relação com o plano proprietário. Verifique que um ID de recurso de outro usuário não permita leitura nem alteração.
6. Verifique também consistência entre recursos relacionados: um tópico associado a uma sessão deve pertencer ao mesmo plano/cronograma esperado.

### Critério de aceite

- A listagem de um usuário nunca inclui planos de outro.
- Usuário A não lê, edita ou exclui plano de usuário B, mesmo conhecendo o UUID.
- A mesma proteção vale para endpoints de tópicos, sessões, cronogramas, KPIs e histórico.

---

## Etapa 9 — Validar com testes de segurança e PostgreSQL

Use `spring-security-test` com MockMvc para testar a cadeia de filtros e mantenha Testcontainers/PostgreSQL para validar migrations, constraints e consultas reais.

### Casos mínimos

1. Cadastro grava hash e normaliza e-mail.
2. Cadastro rejeita e-mail duplicado sem diferenciar caixa.
3. Login correto cria autenticação persistente; senha incorreta não autentica.
4. Endpoint privado sem autenticação é recusado.
5. Endpoint público funciona anonimamente.
6. Operação mutável sem CSRF falha; com token válido funciona.
7. Logout encerra sessão e limpa o cookie.
8. Usuário A não acessa recursos do usuário B por nenhum endpoint.
9. Usuário não consegue atribuir papel administrativo no cadastro ou atualização de perfil.
10. Health check continua acessível sem expor detalhes sensíveis.

### Critério de aceite

- Testes unitários, de segurança e integração PostgreSQL passam.
- Os testes de propriedade verificam requisições reais a controllers/serviços, não apenas a existência de um método de autorização.
- Nenhum teste depende de desabilitar CSRF ou de deixar todas as rotas públicas.

---

## Etapa 10 — Preparar configuração segura para ambientes

Antes de disponibilizar o sistema:

- Remova credenciais padrão de banco de ambientes não locais e injete segredos por variáveis de ambiente/secret manager.
- Use HTTPS e cookies `Secure` em produção.
- Revise os níveis de logging: não registre senhas, tokens, cookies ou parâmetros SQL que possam revelar dados pessoais.
- Considere limite de tentativas e monitoramento para cadastro/login.
- Defina processo seguro de recuperação de senha antes de abrir o cadastro publicamente.
- Restrinja detalhes do Actuator e erros retornados pela API.
- Se houver várias instâncias, configure armazenamento compartilhado de sessão.

---

## Keycloak: quando reconsiderar

Reavalie Keycloak ou outro provedor OIDC quando surgir pelo menos uma necessidade concreta:

- SSO entre vários produtos;
- login Google/GitHub ou outro provedor;
- MFA administrado centralmente;
- federação com uma organização;
- vários clientes independentes consumindo a API;
- equipe responsável por administrar identidades fora do ciclo de deploy da aplicação.

Quando isso acontecer, a aplicação pode trocar a fonte de autenticação para OIDC, mas deve continuar mantendo o seu identificador interno e a relação de propriedade dos planos. Não use o Keycloak como substituto para as verificações de acesso a dados.

## Documentação oficial do Spring

- [Spring Security 6.5 — configuração Java](https://docs.spring.io/spring-security/reference/6.5/servlet/configuration/java.html)
- [Spring Security 6.5 — autorização de requisições HTTP](https://docs.spring.io/spring-security/reference/6.5/servlet/authorization/authorize-http-requests.html)
- [Spring Security 6.5 — autenticação por senha e `DaoAuthenticationProvider`](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/passwords/index.html)
- [Spring Security 6.5 — armazenamento de senhas](https://docs.spring.io/spring-security/reference/6.5/features/authentication/password-storage.html)
- [Spring Security 6.5 — persistência do `SecurityContext`](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/persistence.html)
- [Spring Security 6.5 — gerenciamento de sessão](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/session-management.html)
- [Spring Security 6.5 — proteção CSRF e SPA](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html)
- [Spring Security 6.5 — testes de integração com MockMvc](https://docs.spring.io/spring-security/reference/6.5/servlet/test/mockmvc/index.html)
