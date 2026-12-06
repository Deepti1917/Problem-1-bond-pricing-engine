IMAGE_NAME := bond-pricing-engine

.PHONY: test build run docker-build docker-run docker-serve

test:
	mvn test

build:
	mvn clean package

run: docker-build docker-run

docker-build:
	docker build -t $(IMAGE_NAME) .

docker-run:
	docker run --rm $(IMAGE_NAME)

docker-serve:
	docker run --rm -p 8080:8080 $(IMAGE_NAME) --server.port=8080