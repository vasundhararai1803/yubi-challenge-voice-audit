.PHONY: run test audit env down

BENCH_CALLS ?= 100000
BENCH_SEED ?= 42
APP_PORT ?= 8080
OUT ?= results/audit-results.json
export APP_PORT

# One command, end to end: build (runs the full test suite inside the pinned JDK image),
# start PostgreSQL + the app, run the 100k-call benchmark, then leave the dashboard live.
run: env
	docker compose up -d --build --wait
	@echo "Running $(BENCH_CALLS)-call benchmark in isolated 'benchmark' schema..."
	docker compose run --rm -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
		-e SPRING_DATASOURCE_URL="jdbc:postgresql://postgres:5432/voiceaudit?currentSchema=benchmark" \
		-e SPRING_FLYWAY_SCHEMAS=benchmark -e SPRING_FLYWAY_CREATE_SCHEMAS=true \
		-e BENCH_CALLS=$(BENCH_CALLS) -e BENCH_SEED=$(BENCH_SEED) app --benchmark
	@echo ""
	@echo "Dashboard: http://localhost:$(APP_PORT)"
	@echo "Swagger:   http://localhost:$(APP_PORT)/swagger-ui.html"
	@echo "API Key:   $$(grep '^AUDIT_API_KEY=' .env | cut -d= -f2)"

# Unit, invariant, property-based and adversarial tests, in the same pinned JDK as the image.
test:
	docker build --target build --progress=plain .

# Audit your own calls offline: make audit FILE=samples/calls.json [OUT=results/audit-results.json]
audit: env
	@test -n "$(FILE)" || { echo "Usage: make audit FILE=path/to/calls.json [OUT=results/audit-results.json]"; exit 1; }
	@mkdir -p "$(dir $(OUT))"
	docker compose run --rm --user "$$(id -u):$$(id -g)" -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
		-v "$(abspath $(dir $(FILE))):/input:ro" -v "$(abspath $(dir $(OUT))):/output" \
		app --audit-file=/input/$(notdir $(FILE)) --audit-out=/output/$(notdir $(OUT))

# Create .env, or fill in whichever credential is missing or blank, with random values.
env:
	@touch .env
	@grep -q '^POSTGRES_PASSWORD=.' .env || { sed -i.bak '/^POSTGRES_PASSWORD=/d' .env && rm -f .env.bak && echo "POSTGRES_PASSWORD=$$(openssl rand -hex 12)" >> .env && echo "Generated POSTGRES_PASSWORD in .env"; }
	@grep -q '^AUDIT_API_KEY=.' .env || { sed -i.bak '/^AUDIT_API_KEY=/d' .env && rm -f .env.bak && echo "AUDIT_API_KEY=$$(openssl rand -hex 16)" >> .env && echo "Generated AUDIT_API_KEY in .env"; }

down:
	docker compose down -v
