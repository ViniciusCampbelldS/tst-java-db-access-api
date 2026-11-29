# Backend

API Spring Boot com persistência PostgreSQL.

Configure `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` e `SPRING_DATASOURCE_PASSWORD` no ambiente. Obtenha os valores com o responsável pela instalação e mantenha credenciais fora do repositório.

Use uma base isolada e dados fictícios para os testes. Execute `mvn test` com a versão de Java indicada na configuração do projeto. Consulte as migrations antes de alterar o banco.
