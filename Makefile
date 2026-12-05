.PHONY: run test down

BENCH_CALLS ?= 100000
BENCH_SEED ?= 42

run:
	docker compose up -d --build
	@$(MAKE) test
	@echo "Running $(BENCH_CALLS)-call benchmark against PostgreSQL..."
	docker compose run --rm -e SPRING_MAIN_WEB_APPLICATION_TYPE=none -e BENCH_CALLS=$(BENCH_CALLS) -e BENCH_SEED=$(BENCH_SEED) app --benchmark
	@echo "Waiting for dashboard at http://localhost:8080..."
	@for i in $$(seq 1 30); do \
		if curl -sf http://localhost:8080/api/stats/summary >/dev/null 2>&1; then break; fi; \
		sleep 1; \
	done
	@echo ""
	@echo "Dashboard: http://localhost:8080"
	@echo "Swagger:   http://localhost:8080/swagger-ui.html"

test:
	@if ./mvnw -version >/dev/null 2>&1; then \
		./mvnw -B test; \
	else \
		docker run --rm -v "$(PWD)":/workspace -v "$(HOME)/.m2:/root/.m2" -w /workspace maven:3.9.9-eclipse-temurin-21 ./mvnw -B test; \
	fi

down:
	docker compose down -v
