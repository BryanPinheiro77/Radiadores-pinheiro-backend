# 🔧 Radiadores Pinheiro — Backend

Sistema de Gestão Operacional para a oficina Radiadores Pinheiro.

---

## 🛠️ Stack

- **Java 21** + **Spring Boot 4**
- **Spring Security** + **JWT**
- **Spring Data JPA** + **Hibernate**
- **PostgreSQL** (Supabase)
- **SpringDoc OpenAPI** (Swagger UI)
- **OpenPDF** (geração de PDF)
- **Lombok**
- **Maven**

---

## 📦 Módulos

| Módulo | Status |
|--------|--------|
| `auth` | ✅ Concluído |
| `user` | ✅ Concluído |
| `category` | ✅ Concluído |
| `product` | ✅ Concluído |
| `sale` | ✅ Concluído |
| `despesa` | ✅ Concluído |
| `restock` | ✅ Concluído |
| `report` | ✅ Concluído |

---

## 🚀 Como rodar localmente

### Pré-requisitos

- Java 21+
- Maven
- Conta no [Supabase](https://supabase.com)
- IntelliJ IDEA (recomendado)

### Configuração

1. Clone o repositório:
```bash
git clone -b develop https://github.com/BryanPinheiro77/Radiadores-pinheiro-backend.git
cd Radiadores-pinheiro-backend
```

2. Crie o arquivo `src/main/resources/application-local.properties` (não versionado):
```properties
spring.datasource.url=jdbc:postgresql://<seu-host-supabase>:5432/postgres
spring.datasource.username=<seu-usuario-supabase>
spring.datasource.password=<sua-senha-supabase>
jwt.secret=<seu-jwt-secret>
```

3. Configure o perfil `local` no IntelliJ:
   - **Run → Edit Configurations**
   - Em **Environment variables** adicione: `SPRING_PROFILES_ACTIVE=local`

4. Rode a aplicação:
```bash
./mvnw spring-boot:run
```

---

## Cache e desempenho do dashboard

O dashboard continua usando uma única requisição HTTP em `/api/dashboard/summary`.
O backend monta essa resposta a partir de quatro caches Caffeine independentes:
receitas, despesas, análise comercial das vendas e estoque crítico. Não existe
mais um cache adicional do resumo completo, para evitar invalidar partes que não
mudaram. Cada resposta recompõe lucro, margem e saldo com os blocos disponíveis.

| Alteração | Caches do dashboard invalidados |
|---|---|
| Criar/excluir venda | Receitas, análise de vendas, estoque crítico |
| Criar/editar/excluir despesa | Despesas |
| Alterar produto | Análise de vendas, estoque crítico |
| Alterar categoria de produto | Análise de vendas |

A invalidação abrange todos os períodos do grupo afetado. Uma venda, por exemplo,
não invalida despesas. As invalidações ocorrem após o commit e não são aplicadas
em rollback. Dentro de transações de escrita, as leituras ignoram o cache para
não compartilhar dados ainda não confirmados. Chamadas simultâneas compartilham
o cálculo de cada bloco. Acertos de cache são verificados antes de abrir uma
transação de leitura.

Cada cache tem limite de **200 entradas** e expiração de **5 minutos após a
gravação**. O limite é de entradas, não de bytes. Ajuste com:

```properties
CACHE_SPEC=maximumSize=200,expireAfterWrite=5m,recordStats
```

Os totais financeiros são separados por período; as séries mensais são separadas
pelo mês atual, independentemente do período solicitado. Esses blocos são
compartilhados entre dashboard e relatórios.
O gráfico mantém seis meses, preenche meses vazios com zero e usa intervalos
semiabertos, incluindo frações de segundo no último dia. Receitas e despesas
calculam os totais do período e acumulado em uma consulta por grupo, além de uma
consulta mensal por grupo. A análise busca vendas, itens, produtos e categorias
juntos; o estoque consulta apenas os produtos abaixo do mínimo, sem carregar o
catálogo inteiro. O contrato JSON permanece igual.

O cabeçalho `Server-Timing` informa a duração da montagem do resumo no backend
em milissegundos (por exemplo, `dashboard;dur=12.34`). Esse tempo não inclui o
filtro de autenticação, serialização da resposta nem a rede. Pode ser conferido
na resposta pelo painel Network do navegador para medir produção após o deploy.

Verificação: `./mvnw test`. Em H2 local com 60 vendas, 30 produtos e 6 categorias,
a primeira montagem passou de **68 para 6 consultas SQL**. Uma venda exige 4
consultas para renovar seus blocos, sem SQL de despesas; uma despesa exige 2,
sem SQL de vendas ou estoque. Uma montagem com todos os blocos em cache não
executa SQL do dashboard. Há também teste HTTP autenticado para cache frio e
quente; a autenticação continua consultando o usuário no banco. Essas medições
locais não representam latência medida com os dados de produção.

Os caches são locais a cada instância e se perdem ao reiniciar. Mudanças diretas
no banco ou em outra instância podem levar até a expiração para aparecer. As
listagens de produtos, vendas e despesas continuam sem cache no backend.

## Listagens e geração de relatórios

As listagens mantêm paginação no banco. Produtos e despesas carregam suas
categorias junto com os registros da página, evitando consultas por categoria.
Vendas primeiro pagina os IDs e depois busca os itens apenas dessas vendas,
preservando a ordenação solicitada. Não há paginação de coleções em memória.
Vendas, produtos e despesas limitam o tamanho da página a 50 registros.

`GET /api/reports/summary?start=YYYY-MM-DD&end=YYYY-MM-DD` retorna o relatório e
os três gráficos por categoria em uma resposta: `report`, `categoryRevenue`,
`categoryExpenses` e `categoryProfit`. Os endpoints anteriores continuam
disponíveis. O cabeçalho `Server-Timing` informa `report;dur=...` para essa montagem.

A análise comercial e os agrupamentos de receitas/lucros por categoria usam a
mesma leitura de vendas. Despesas por categoria são agregadas diretamente no
banco. Os cálculos reaproveitam os caches do dashboard; o gráfico de despesas
por categoria possui cache próprio, invalidado ao alterar despesas ou suas
categorias. O agrupamento preserva categorias históricas dos itens e continua
excluindo lançamentos sem categoria dos gráficos, sem excluí-los dos totais.

No cenário H2 local com 60 vendas, 60 produtos, 60 despesas e 12 categorias de
cada tipo, as contagens de SQL do serviço foram:

| Leitura | Antes | Depois |
|---|---:|---:|
| Página de 20 vendas | 22 | 3 |
| Página de 20 produtos | 14 | 2 |
| Página de 20 despesas | 14 | 2 |
| Relatório completo, cache frio | 19 | 5 |

Após carregar o dashboard do mesmo período, o relatório precisa de apenas uma
consulta adicional para despesas por categoria. Uma nova geração com os blocos
em cache não executa SQL do relatório. As contagens não incluem autenticação,
e não representam latência medida em produção.

---

## 📄 Documentação da API

Com a aplicação rodando, acesse:

- **Swagger UI:** [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- **OpenAPI JSON:** [http://localhost:8080/api-docs](http://localhost:8080/api-docs)

### Autenticação

1. Crie um usuário via `POST /users`
2. Faça login via `POST /auth/login` — retorna um token JWT
3. No Swagger, clique em **Authorize 🔒** e cole o token

---

## 🗂️ Endpoints principais

| Módulo | Base URL |
|--------|----------|
| Auth | `/auth/login` |
| Usuários | `/users` |
| Categorias | `/categories` |
| Produtos | `/products` |
| Vendas | `/sales` |
| Despesas | `/api/expenses` |
| Reposição de estoque | `/restock/suggestions`, `/restock/orders` |
| Relatórios | `/api/reports` |

---

## 🌿 Branches

| Branch | Descrição |
|--------|-----------|
| `main` | Produção |
| `develop` | Integração |
| `feat/bryan` | Desenvolvimento Bryan |
| `feat/luiz` | Desenvolvimento Luiz |

**Fluxo:** `feat/*` → PR para `develop` → revisão → merge

---

## 📁 Estrutura de Pacotes

```
com.radiadorespinheiro
├── auth/          # Autenticação JWT
├── user/          # Gestão de usuários
├── category/      # Categorias de produto
├── product/       # Produtos e estoque
├── sale/          # Vendas e serviços
├── expense/       # Despesas e categorias de despesa
├── restock/       # Reposição de estoque e geração de PDF
├── report/        # Relatórios e indicadores financeiros
└── common/        # Exceções, configurações globais
```

---

## 👥 Time

- **Bryan Pinheiro** — [@BryanPinheiro77](https://github.com/BryanPinheiro77)
- **Luiz Fernando** — [@LuizFernandoReisFranca](https://github.com/luizfernandoreisfranca)

---

## ⚖️ Licença

Este projeto está licenciado sob a [MIT License](LICENSE).
