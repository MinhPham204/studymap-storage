/**
 * STORAGE-DB -- tai lieu MongoDB theo source Storage Service hien tai.
 * Xem truc quan tu thu muc goc StudyMap:
 *   node storage-service/src/main/resources/db/mongo/storage-db.js
 * Chi xem tong quan:
 *   node storage-service/src/main/resources/db/mongo/storage-db.js --summary
 *
 * File chi in tai lieu: KHONG ket noi hoac sua database/MinIO, khong tao index,
 * khong chen du lieu. Khong phai SQL, migration hay backup du lieu dang chay.
 * Spring Boot khong tu dong thuc thi file nay.
 *
 * Nguon: com/memap/storage/entity/{FileMetadata,RoadmapStorage}.java,
 * model/RoadmapAssetType.java, repository/*.java, storage/MinioStorageBackend.java.
 * Snapshot metadata MongoDB: 2026-10-22, 2 collections, 3 documents.
 * Snapshot khong chua noi dung document, mat khau hay du lieu file.
 *
 * MongoDB khong co SQL tables/foreign keys. Fields duoi day la tai lieu Java,
 * khong phai JSON Schema validator ap dat tren MongoDB.
 * @Id String co the duoc Spring Data chuyen sang ObjectId neu chuoi hop le;
 * khong gia dinh tat ca _id la UUID. _class co the duoc Spring Data them vao.
 * Java Long -> BSON Long; Integer -> Int32. LocalDateTime duoc chuyen sang
 * BSON Date qua Spring Data converter (phu thuoc timezone cua converter).
 * Truong khong co gia tri co the vang mat/null; khong tu them NOT NULL/default.
 */

const index = (name, key, options = {}) => ({ name, key, ...options });

const database = {
  name: "storage-db",
  engine: "MongoDB 7",
  container: "memap-mongo",
  uri: {
    docker: "mongodb://mongodb:27017/storage-db?directConnection=true",
    local: "mongodb://localhost:27017/storage-db?directConnection=true"
  },
  enums: {
    RoadmapAssetType: ["ROADMAP_IMAGE", "ROADMAP_RESOURCE", "NODE_RESOURCE", "NODE_INLINE_MEDIA"]
  },
  collections: {
    file_metadata: {
      source: "entity/FileMetadata.java",
      description: "Thong tin file; noi dung nhi phan duoc luu o MinIO hoac local backend.",
      fields: {
        _id: "Java String -- @Id; ID file noi bo Storage",
        name: "String -- ten file do ung dung luu",
        originalName: "String -- ten file goc",
        contentType: "String -- MIME type",
        size: "Long -- kich thuoc file theo byte",
        md5Checksum: "String -- checksum MD5",
        storagePath: "String -- MinIO object key hoac local storage path, tuy backend",
        ownerId: "String -- nguoi so huu/upload file; @Indexed",
        roadmapId: "String -- roadmap lien quan; @Indexed",
        roadmapOwnerId: "String -- chu so huu roadmap; @Indexed",
        roadmapAssetType: "String -- nghiep vu chuan hoa theo RoadmapAssetType, entity van la String",
        createdAt: "LocalDateTime -> Date -- @CreatedDate",
        updatedAt: "LocalDateTime -> Date -- @LastModifiedDate"
      },
      declaredIndexes: [
        index("ownerId_1", { ownerId: 1 }),
        index("roadmapId_1", { roadmapId: 1 }),
        index("roadmapOwnerId_1", { roadmapOwnerId: 1 }),
        index("idx_roadmapOwnerId_roadmapId", { roadmapOwnerId: 1, roadmapId: 1 })
      ],
      notes: [
        "Khong co @Field doi ten: keys duoc giu dang camelCase.",
        "Khong co @DBRef, foreign key, soft-delete flag hay unique checksum trong entity.",
        "Repository loc theo ownerId/roadmapId, tim originalName va thong ke theo roadmapOwnerId."
      ]
    },
    roadmap_storage: {
      source: "entity/RoadmapStorage.java",
      description: "Dung luong da dung, quota va so luong file cua mot roadmap.",
      fields: {
        _id: "Java String -- @Id; khac roadmapId",
        roadmapId: "String -- @Indexed(unique=true)",
        ownerId: "String -- chu so huu roadmap",
        usedStorage: "Long -- byte da dung; @Builder.Default = 0L",
        maxStorage: "Long -- quota byte; nghiep vu lay tu Payment Service, khong co default trong entity",
        fileCount: "Integer -- @Builder.Default = 0",
        createdAt: "LocalDateTime -> Date -- @CreatedDate",
        updatedAt: "LocalDateTime -> Date -- @LastModifiedDate"
      },
      declaredIndexes: [index("roadmapId_1", { roadmapId: 1 }, { unique: true })],
      notes: [
        "Default la gia tri Lombok builder, khong phai server-side default cua MongoDB.",
        "unique roadmapId la khai bao Java; xem liveSnapshot de biet index thuc te.",
        "Repository tim bang roadmapId va liet ke bang ownerId."
      ]
    }
  },
  relationships: [
    "file_metadata.roadmapId -> roadmap_storage.roadmapId (quan he logic, khong phai _id/DBRef).",
    "roadmapId -> RoadMap._id trong roadmap-db (lien service, khong co MongoDB foreign key).",
    "ownerId va roadmapOwnerId tham chieu nguoi dung qua Profile/Keycloak (logic).",
    "file_metadata.storagePath -> object key trong bucket MinIO khi app.storage.backend=minio.",
    "file_metadata.size duoc dung trong thong ke dung luong; roadmap_storage giu so lieu/quota theo nghiep vu."
  ],
  fileBackend: {
    default: "minio",
    configPath: "app.storage.minio trong application.yaml",
    endpointVariable: "STORAGE_MINIO_ENDPOINT",
    bucketVariable: "STORAGE_MINIO_BUCKET -- mac dinh memap-files",
    objectKeyPattern: "year/month/UUID + extension (MinioStorageBackend.store)",
    note: "File nhi phan va bucket khong nam trong MongoDB. File nay khong export hay tao MinIO objects."
  },
  // Day la ket qua aggregation/model trong Java, KHONG phai collections moi.
  computedModels: {
    RoadmapStorageUsageItem: {
      roadmapId: "String", totalBytes: "long -- sum(size)", fileCount: "long -- count",
      lastUploadedAt: "LocalDateTime -- max(createdAt)", maxStorage: "Long -- bo sung tu roadmap_storage"
    },
    RoadmapStorageUsageSummary: {
      totalBytes: "long -- sum(size)", totalFiles: "long -- count",
      roadmapCount: "long -- so roadmapId khac nhau"
    }
  },
  indexPolicy: [
    "declaredIndexes la metadata trong @Indexed/@CompoundIndex, khong khang dinh index da duoc tao.",
    "Source hien tai khong bat auto-index-creation va khong co initializer tao index rieng.",
    "Live snapshot chi co index _id_ tren hai collections. MongoDB tu tao unique index _id_.",
    "File chi mo ta index mong doi; khong tu tao unique index roadmapId tren du lieu hien co."
  ],
  liveSnapshot: {
    capturedOn: "2026-10-22",
    database: "storage-db",
    collections: {
      file_metadata: { documents: 2, options: {}, indexes: [index("_id_", { _id: 1 })] },
      roadmap_storage: { documents: 1, options: {}, indexes: [index("_id_", { _id: 1 })] }
    }
  }
};

if (typeof module !== "undefined") module.exports = database;

if (typeof require !== "undefined" && require.main === module) {
  console.log(`${database.name} | ${database.engine} | ${database.container}`);
  console.log(`Snapshot: ${database.liveSnapshot.capturedOn} (khong phai truy van realtime)`);
  console.table(Object.entries(database.collections).map(([collection, definition]) => ({
    collection,
    fields: Object.keys(definition.fields).length,
    documents: database.liveSnapshot.collections[collection].documents,
    declaredIndexes: definition.declaredIndexes.length,
    liveIndexes: database.liveSnapshot.collections[collection].indexes.length
  })));
  if (!process.argv.includes("--summary")) {
    for (const [collection, definition] of Object.entries(database.collections)) {
      console.log(`\n=== ${collection} (${definition.source}) ===`);
      console.log(definition.description);
      console.table(Object.entries(definition.fields).map(([field, type]) => ({ field, type })));
      console.log("Annotation indexes:", JSON.stringify(definition.declaredIndexes, null, 2));
      console.log("Live indexes:", JSON.stringify(database.liveSnapshot.collections[collection].indexes, null, 2));
      definition.notes.forEach(note => console.log("Note:", note));
    }
    console.log("\nEnums:", database.enums);
    console.log("\nRelationships:", database.relationships);
    console.log("\nFile backend:", database.fileBackend);
    console.log("\nIndex policy:", database.indexPolicy);
    for (const [name, fields] of Object.entries(database.computedModels)) {
      console.log(`\n=== Aggregation model: ${name} (khong phai collection) ===`);
      console.table(Object.entries(fields).map(([field, type]) => ({ field, type })));
    }
  }
}
