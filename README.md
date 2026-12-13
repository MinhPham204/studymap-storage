# studymap-storage

File service of [StudyMap](https://github.com/MinhPham204/studymap-platform), a learning platform built around visual roadmaps. It stores lesson resources, images, assignment files and community media, and decides who may open each file.

**Stack:** Java 21 · Spring Boot 3.5.10 · MinIO (S3 API) · MongoDB · RabbitMQ · gRPC

## Features

- **Upload and download** up to 1 GB per request, with an MD5 checksum stored for every file.
- **Video seeking** through HTTP range requests.
- **Access decided per request.** Knowing a file's ID is not enough: the service checks that the file is still used somewhere the caller may see. Responses are not cached.
- **Quotas from the user's plan.** Space is reserved before a roadmap upload, then confirmed, or released if the upload fails. Limits change when a subscription starts or ends.
- **Community media rules.** PNG, JPEG and WebP up to 5 MB, MP4 up to 50 MB.
- **Two storage backends.** MinIO by default, or the local file system.
- **Admin overview** of storage used and files with missing objects.

## How access is checked

```mermaid
sequenceDiagram
    participant B as Browser
    participant G as Gateway
    participant S as studymap-storage
    participant R as studymap-roadmap
    B->>G: GET /storage/file/{id}/access
    G->>S: forward, with the user's token if signed in
    S->>R: gRPC: may this user open the file?
    R-->>S: allowed or denied
    S-->>B: file content, or 403
```

The [roadmap service](https://github.com/MinhPham204/studymap-roadmap) knows where a file is used: a roadmap version, a class allocation, a quiz attempt or a community post. Guests can open only files that belong to public content. If the check cannot be completed, access is denied.

## API

Base URL: `http://localhost:8088/storage`, or `http://localhost:8090/storage` through the [gateway](https://github.com/MinhPham204/studymap-gateway).

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/file/upload` | Upload; `purpose=COMMUNITY` applies the community limits |
| `POST` | `/file/upload-for-roadmap` | Upload that counts toward a roadmap's quota |
| `GET` | `/file/{fileId}` | File information |
| `GET` | `/file/{fileId}/access` | Open in the browser |
| `GET` | `/file/{fileId}/download` | Download as an attachment |
| `DELETE` | `/file/{fileId}` | Delete, uploader only |
| `GET` | `/file/my-files` | Files uploaded by the user |
| `GET` | `/file/my-roadmap-storage/summary`, `/items` | Storage used by the user's roadmaps |
| `GET` | `/file/admin/operations/storage/usage`, `/files` | Admin overview |
| `POST`, `DELETE` | `/file/internal/**` | File references and deletion for other services; internal API key |

gRPC on port 9088: `FileLookupService`, defined in [file_lookup.proto](src/main/proto/storage/file_lookup.proto).

Full models are in Swagger UI: http://localhost:8088/storage/swagger-ui.html

## Configuration

Copy `.env.example` to `.env`. The main variables are:

| Variable | Default / purpose |
| --- | --- |
| `STORAGE_MONGO_URI` | `mongodb://localhost:27017/storage-db?directConnection=true` |
| `STORAGE_MINIO_ENDPOINT` | `http://localhost:9000` |
| `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` | MinIO credentials. If absent, `STORAGE_MINIO_ACCESS_KEY` and `STORAGE_MINIO_SECRET_KEY` are used |
| `STORAGE_MINIO_BUCKET` | `memap-files`, created at startup |
| `STORAGE_BASE_URL` | Public address used in file links |
| `ROADMAP_GRPC_ADDRESS` | `static://localhost:9083` |
| `PAYMENT_SERVICE_URL`, `INTERNAL_API_KEY` | Plan limits from the payment service |
| `STORAGE_INTERNAL_API_KEY` | Key expected on `/file/internal/**` |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | Subscription events |

To store files on disk instead of MinIO, set `app.storage.backend=local` and `app.storage.local.base-dir`.

## Run

With the whole stack, follow the [platform setup guide](https://github.com/MinhPham204/studymap-platform#getting-started). To run only this service you need Java 21, MongoDB, MinIO, RabbitMQ and the roadmap service:

```bash
./mvnw spring-boot:run   # ./mvnw.cmd on Windows
./mvnw test
```

The repository test clears its collection, so run the tests against a disposable MongoDB database.

Health: http://localhost:8088/storage/actuator/health

## Project structure

```text
src/main/java/com/memap/storage/
├── controller/   # Files, quotas, internal and admin endpoints
├── service/      # Upload flow, quota reservation, community limits
├── storage/      # MinIO and local file backends
├── grpc/         # Access checks (client), file lookup (server)
├── messaging/    # Subscription events
├── client/       # Payment service client
└── config/       # Security, MinIO, RabbitMQ
src/main/resources/db/mongo/storage-db.js   # Reference of collections
```
