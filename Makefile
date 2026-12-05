# Requires only Docker and make. Everything else (JDK, Maven, dependencies) lives in pinned images.
IMAGE ?= yubi-bond-engine:1.0.0
DOCKER_RUN = docker run --rm --network none $(IMAGE)

.PHONY: run build test bench test-local clean

## run: build the image (compiles + runs all tests), then price the sample data in data/ offline.
##      Report: out/report.json (summary on stderr). Same inputs always give the same bytes.
run: build
	mkdir -p out
	$(DOCKER_RUN) run --data /app/data > out/report.json
	@echo "wrote out/report.json"

## build: production image; fails if any test fails.
build:
	docker build -t $(IMAGE) .

## test: full test suite (unit, edge-case, invariant, property, SUBMISSION.md word limit) in the build stage.
test:
	docker build --target build --progress=plain -t $(IMAGE)-test .

## bench: latency p50/p95/p99, throughput and parallel speedup on a SYNTHETIC seeded portfolio
##        (base load 1,000 bonds; 5,000; 10,000 = 10x) at 1/2/4/8/all threads -> out/bench.json.
BENCH_ARGS ?= --sizes 1000,5000,10000 --reps 5
bench: build
	mkdir -p out
	$(DOCKER_RUN) bench --data /app/data $(BENCH_ARGS) > out/bench.json
	@cat out/bench.json

## test-local: same tests via the pinned Maven Wrapper, without Docker.
test-local:
	./mvnw -B -ntp verify

clean:
	-docker image rm $(IMAGE) $(IMAGE)-test
	-rm -rf target
