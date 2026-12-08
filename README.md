# Storage Service

MeMap's backend for file objects, MongoDB file metadata, roadmap attribution, storage usage, and quota integration. HTTP **8088**, servlet context **`/storage`**; gRPC **9088**.

Current manifests use Java 21, Spring Boot **3.5.10**, Spring Data MongoDB, MinIO SDK, RabbitMQ, gRPC, Spring Security, and SpringDoc. This README was checked against workspace source on 2026-10-22.

## Data and storage backends

- MongoDB database **`storage-db`** in StudyMap's `memap-mongo` stores `file_metadata` and `roadmap_storage`.
- MinIO stores object bytes, not application metadata. The default bucket is `memap-files` and object keys use year/month/UUID plus extension.
- `app.storage.backend` selects `minio` (current YAML default) or `local`. Local storage is an explicitly selected alternative, **not** an automatic fallback after MinIO failure.
- `MinioStorageBackend` checks/creates the bucket at initialization. Local backend uses `app.storage.local.base-dir`, default `/data/storage/files`.
- Multipart limits are **1024 MB for both a file and the whole request**. This does not grant an equal roadmap quota; quota is checked separately.

See [storage-db.js](src/main/resources/db/mongo/storage-db.js) for readable metadata fields, relationships, enum definitions, and index observations. It is schema documentation, not a live data export, object backup, or automatic startup migration.

## API reference

Direct base: `http://localhost:8088/storage`; Gateway base: `http://localhost:8090/storage`. Append the relative paths below.

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/file/upload` | Multipart upload, optional roadmap attribution |
| POST | `/file/upload-for-roadmap` | Multipart upload requiring roadmap parameters at the controller |
| GET | `/file/{fileId}/download` | Authenticated attachment download |
| GET | `/file/{fileId}/access` | Public inline object access |
| GET | `/file/{fileId}` | Authenticated file metadata |
| GET | `/file/my-files` | Current uploader's files |
| DELETE | `/file/{fileId}` | Owner-only normal deletion |
| DELETE | `/file/internal/{fileId}` | Shared-key internal deletion |
| GET | `/file/my-roadmap-storage/summary` | Current roadmap owner's aggregate usage |
| GET | `/file/my-roadmap-storage/items` | Current roadmap owner's per-roadmap usage |
| GET | `/file/my-roadmap-storage/{roadmapId}/files` | Current uploader's files for a roadmap |
| GET | `/file/roadmap-storage/{roadmapOwnerId}/summary` | Specified owner's usage summary |
| GET | `/file/roadmap-storage/{roadmapOwnerId}/items` | Specified owner's per-roadmap usage |
| GET | `/file/roadmap/{roadmapId}` | ADMIN file listing with optional search/pagination |
| PUT | `/roadmap-storage/quota` | Update existing roadmap quotas for a specified owner |

Normal JSON envelopes use `code: 1000` and payload **`result`**, not Payment's `data`. Download/access return resources with Content-Disposition, Content-Length, Content-Type, and the stored Content-MD5 value.

The general upload accepts multipart `file`, optional `customName`, `roadmapId`, and `roadmapAssetType`. The roadmap-specific controller requires `roadmapId` and `roadmapAssetType`. The current enum names are **ROADMAP_IMAGE**, **ROADMAP_RESOURCE**, **NODE_RESOURCE**, **NODE_INLINE_MEDIA**; `THUMBNAIL` and `ATTACHMENT` in older examples are not enum values. The upload implementation currently stores the nonblank asset-type string without invoking the enum parser, so the enum does not by itself enforce HTTP input validation.

Quota-update body contains `ownerId` and `maxStorageCapacity` (bytes). The current controller has no ADMIN method annotation on that endpoint, nor on the specified-owner summary/items endpoints; the service filter requires authentication. Only `/file/roadmap/{roadmapId}` is explicitly annotated ADMIN among those listing routes. Do not label every owner-specific route admin-only.

## Upload, access, and quota behavior

1. Upload resolves the authenticated user and rejects empty files.
2. If a roadmap ID is supplied, it calls Roadmap gRPC to check existence/access and obtain the roadmap owner.
3. With an owner, it checks/increments the roadmap's quota record.
4. It calculates MD5, writes the backend object, then saves MongoDB metadata and returns an API download URL.

These operations are separate; quota bookkeeping, object storage, and metadata writes are not wrapped in a distributed transaction. General uploads without a roadmap ID do not use roadmap quota accounting.

Public `/access` is permitted by both Storage and Gateway for inline display. `/download` and metadata reads require authentication, but the current `download`/metadata lookup does not check uploader ownership. Normal deletion checks the uploader's `ownerId`; internal deletion uses the shared-key route.

[PaymentServiceClient.java](src/main/java/com/memap/storage/client/PaymentServiceClient.java) requests `/api/v1/subscriptions/internal/plan-limits-for-user?userId=...` with header `X-Internal-Api-Key`. That route is absent from current Payment source, so this integration currently falls back to **1,073,741,824 bytes (1 GiB)** on failure/missing/nonpositive results. Do not describe paid-tier quota synchronization as fully operational.

RabbitMQ exchange `payment.events` binds queues `storage.subscription.created` and `storage.subscription.cancelled` to matching routing keys. Listeners fetch the owner's limit through that Payment client and update existing `roadmap_storage` records. Current Payment subscription mutations/webhook business handlers remain incomplete; configured bindings alone do not establish a working upgrade/cancel billing flow.

## Security and internal calls

- Storage uses `TrustedGatewayJwtDecoder`, parsing forwarded JWT claims without independent signature/issuer/expiry verification. External user requests rely on Gateway validation.
- Swagger/OpenAPI, Actuator, and `/file/*/access` are public in Storage's filter. Other normal APIs require JWT.
- `/file/internal/**` is exempted from JWT by Storage but checked by `InternalApiKeyFilter` using **`X-Internal-Api-Key`** matching **`STORAGE_INTERNAL_API_KEY`**. Missing/invalid keys return HTTP 403 with code 4031.
- Gateway still authenticates internal paths, so API-key-only service-to-service requests use direct `http://storage-service:8088/storage/file/internal/...` addresses.
- `INTERNAL_API_KEY` configures Storage's outgoing Payment request; it is a different purpose from `STORAGE_INTERNAL_API_KEY`.
- `KEYCLOAK_ISSUER_URI` and `KEYCLOAK_JWK_SET_URI` are not read by this service's current decoder/configuration.

gRPC `FileLookupService` provides single/batch file-info lookup on 9088. Current transport security is disabled. Root Compose publishes only HTTP 8088; container clients can use `storage-service:9088` internally.

## Configuration and shared MinIO credentials

[application.yaml](src/main/resources/application.yaml) imports `optional:file:.env[.properties]` relative to the process working directory.

| Variable | Default / meaning |
| --- | --- |
| `STORAGE_MONGO_URI` | `mongodb://localhost:27017/storage-db?directConnection=true` |
| `STORAGE_MINIO_ENDPOINT` | `http://localhost:9000` |
| `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` | Shared credentials; take precedence over legacy Storage credentials |
| `STORAGE_MINIO_ACCESS_KEY`, `STORAGE_MINIO_SECRET_KEY` | Fallback credentials if shared variables are absent; default `minioadmin` |
| `STORAGE_MINIO_BUCKET` | `memap-files` |
| `STORAGE_BASE_URL` | `http://localhost:8088/storage`, used to build download links |
| `STORAGE_INTERNAL_API_KEY` | Internal deletion key; default `changeme-local-dev-only` |
| `STORAGE_GRPC_PORT` | `9088` |
| `ROADMAP_GRPC_ADDRESS` | `static://localhost:9083` |
| `ROADMAP_GRPC_DEADLINE_MS` | `5000` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | `localhost`, `5672` |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | `admin`, `admin` |
| `PAYMENT_SERVICE_URL` | `http://localhost:8087/payment` |
| `INTERNAL_API_KEY` | Outgoing Payment key, default empty |
| `GATEWAY_URL` | `http://localhost:8090`; advertised Swagger server uses `/storage` |
| `SPRING_BOOT_ADMIN_URL` | `http://localhost:8095` |
| `STORAGE_SERVICE_URL` | `http://localhost:8088/storage` for Admin registration |

Root StudyMap `.env.minio` is loaded by both MinIO and Storage through Compose `env_file`. Resolution in Storage is:

```text
access-key = MINIO_ROOT_USER, otherwise STORAGE_MINIO_ACCESS_KEY, otherwise minioadmin
secret-key = MINIO_ROOT_PASSWORD, otherwise STORAGE_MINIO_SECRET_KEY, otherwise minioadmin
```

Host-run Maven imports this service's `.env`, not root `.env.minio` automatically; supply matching credentials to the process or service environment. Root Compose overrides endpoint to `http://minio:9000` and MongoDB to `mongodb:27017/storage-db`. Browser download URLs should remain browser-reachable; `STORAGE_BASE_URL` is different from the internal MinIO endpoint.

## Run

From **StudyMap root**, with credentials/infrastructure prepared:

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build storage-service
docker compose -f docker-compose.yml -f docker-compose.dev.yml logs --tail 100 storage-service
```

See [StudyMap setup](https://github.com/MinhPham204/studymap-platform#readme). Root MinIO has `pull_policy: never`, so its image must already exist locally. Roadmap gRPC must be reachable for roadmap-attributed operations.

For a host-run process, use Java 21 and localhost addresses/credentials in `.env`, then from this repository directory:

```powershell
./mvnw.cmd spring-boot:run
./mvnw.cmd package -DskipTests
```

On Unix use `./mvnw`. To choose local filesystem storage, override property `app.storage.backend=local` and choose a writable `app.storage.local.base-dir`; MinIO is otherwise initialized at startup.

[Service-only Compose](docker-compose.yml) joins external `studymap_memap-network`, loads `.env` and `../.env.minio`, and expects shared infrastructure to exist. It has **no host port mapping** of its own; use root Compose for the documented host URL or provide a port override. It also retains broker settings from `.env`, which must be container-reachable. Dockerfile builds skip tests.

## Health, docs, and tests

- [Health](http://localhost:8088/storage/actuator/health)
- [Swagger UI](http://localhost:8088/storage/swagger-ui.html)
- [OpenAPI JSON](http://localhost:8088/storage/api-docs)

Swagger advertises `${GATEWAY_URL}/storage`; set `GATEWAY_URL=http://localhost:8088` to call directly without Gateway.

```powershell
./mvnw.cmd -Dtest=MinioStorageBackendTest test
./mvnw.cmd test
```

Tests include mocked MinIO/gRPC/upload behavior, model tests, a MongoDB repository slice, and a Spring context smoke test. `MinioStorageBackendTest` mocks the SDK rather than connecting to a real object store. The MongoDB repository test calls `repository.deleteAll()` in setup, so use a disposable test database when running it; the full suite is not an isolated unit-only run. Test source presence is not a claim that tests currently pass.

## StudyMap automation

[notify-studymap.yml](.github/workflows/notify-studymap.yml) sends `storage-service-main-updated` on `main` pushes/manual runs when `STUDYMAP_DISPATCH_TOKEN` is configured, otherwise warns/skips. StudyMap's published updater tracks Storage `main` on its default branch with 15-minute scheduled checks and manual runs.

[Storage main](https://github.com/MinhPham204/studymap-storage/tree/main) opens the branch directly; StudyMap submodule entries open recorded commits.
# Roadmap node file access (A3)

GET requests for a UUID file path are forwarded to the controller's per-request `CanAccessRoadmapFile` gRPC check. Storage owns bytes and file metadata; roadmap-service verifies that `fileId` is referenced by the current Draft/Published snapshot, assignment evidence, the requesting roadmap editor/viewer, current allocation membership, or public Published scope. Service lookup failure denies access. File access/download/info responses use `Cache-Control: no-store` so a public-to-private scope change is checked on the next request. The upload and internal storage routes keep their existing authentication requirements.
