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

## bench: long-running benchmarks (kept out of `make run`).
bench: build
	@echo "bench: not implemented yet (step 8)"

## test-local: same tests via the pinned Maven Wrapper, without Docker.
test-local:
	./mvnw -B -ntp verify

clean:
	-docker image rm $(IMAGE) $(IMAGE)-test
	-rm -rf target
