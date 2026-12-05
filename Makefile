.PHONY: run test down

BENCH_CALLS ?= 100000
BENCH_SEED ?= 42

run:
	@if [ ! -f .env ]; then \
		printf "POSTGRES_PASSWORD=$$(openssl rand -hex 12)\nAUDIT_API_KEY=$$(openssl rand -hex 16)\n" > .env; \
		echo "Generated local .env with random credentials (see .env)"; \
	fi
	docker compose up -d --build
	@$(MAKE) test
	@echo "Running $(BENCH_CALLS)-call benchmark in isolated 'benchmark' schema..."
	docker compose run --rm -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
		-e SPRING_DATASOURCE_URL="jdbc:postgresql://postgres:5432/voiceaudit?currentSchema=benchmark" \
		-e SPRING_FLYWAY_SCHEMAS=benchmark -e SPRING_FLYWAY_CREATE_SCHEMAS=true \
		-e BENCH_CALLS=$(BENCH_CALLS) -e BENCH_SEED=$(BENCH_SEED) app --benchmark
	@echo "Waiting for health check at http://localhost:8080/actuator/health..."
	@for i in $$(seq 1 30); do \
		if curl -sf http://localhost:8080/actuator/health >/dev/null 2>&1; then break; fi; \
		sleep 1; \
	done
	@echo ""
	@echo "Dashboard: http://localhost:8080"
	@echo "Swagger:   http://localhost:8080/swagger-ui.html"
	@echo "API Key:   $$(grep AUDIT_API_KEY .env | cut -d= -f2)"

test:
	@if ./mvnw -version >/dev/null 2>&1; then \
		./mvnw -B test; \
	else \
		docker run --rm -v "$(PWD)":/workspace -v "$(HOME)/.m2:/root/.m2" -w /workspace maven:3.9.9-eclipse-temurin-21 ./mvnw -B test; \
	fi

down:
	docker compose down -v
