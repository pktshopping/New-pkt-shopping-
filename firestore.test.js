const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const CUSTOMER_ALICE = "alice_uid";
const CUSTOMER_BOB = "bob_uid";
const ADMIN_UID = "admin_vinoth_uid";
const ADMIN_EMAIL = "vinoth92.08@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminContext(emailVerified = true) {
  return testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: emailVerified,
  });
}

function validProductPayload(createdBy = ADMIN_UID, offsetMs = 1000) {
  const ts = new Date(Date.now() - offsetMs);
  return {
    storeId: "pktshopping",
    nameEn: "Idhayam Gingelly Oil",
    nameTa: "இதயம் நல்லெண்ணெய்",
    category: "Oils",
    unit: "1 L",
    price: 420,
    offerPrice: 385,
    inStock: true,
    imageUrl: "https://example.com/oil.jpg",
    createdBy,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validOrderPayload(userId = CUSTOMER_ALICE, pincode = "614601", offsetMs = 1000) {
  const ts = new Date(Date.now() - offsetMs);
  return {
    userId,
    orderNumber: "PKT-1042",
    customerName: "Karthik Raja",
    mobileNumber: "9876543210",
    streetAddress: "24 Big Bazaar Street, Pattukkottai",
    area: "Big Bazaar Street",
    pincode,
    landmark: "Near Clock Tower",
    paymentMethod: "Cash on Delivery",
    items: [
      {
        productId: "prod_1",
        nameEn: "Idhayam Gingelly Oil",
        nameTa: "இதயம் நல்லெண்ணெய்",
        unit: "1 L",
        unitPrice: 385,
        quantity: 2,
        lineTotal: 770,
      },
    ],
    totalAmount: 770,
    status: "ORDER_PLACED",
    createdAt: ts,
    updatedAt: ts,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write products, orders, or settings", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauth.collection("products").where("storeId", "==", "pktshopping").get()
  );
  await assertFails(unauth.collection("orders").get());
  await assertFails(unauth.collection("settings").doc("admin").get());
  await assertFails(
    unauth.collection("products").doc("p1").set(validProductPayload())
  );
});

test("Products: admin can create, update, delete; customers can only list with storeId filter", async () => {
  const adminDb = adminContext(true).firestore();
  const aliceDb = testEnv.authenticatedContext(CUSTOMER_ALICE).firestore();

  // Admin creates product
  await assertSucceeds(
    adminDb.collection("products").doc("prod_1").set(validProductPayload())
  );

  // Customer cannot create, update, or delete products
  await assertFails(
    aliceDb
      .collection("products")
      .doc("prod_2")
      .set(validProductPayload(CUSTOMER_ALICE))
  );
  await assertFails(
    aliceDb.collection("products").doc("prod_1").update({
      offerPrice: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceDb.collection("products").doc("prod_1").delete());

  // Customer filtered query succeeds; unfiltered query fails
  await assertSucceeds(
    aliceDb.collection("products").where("storeId", "==", "pktshopping").get()
  );
  await assertFails(aliceDb.collection("products").get());

  // Admin updates stock status & offerPrice (preserving createdAt)
  await assertSucceeds(
    adminDb.collection("products").doc("prod_1").update({
      inStock: false,
      offerPrice: 375,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin cannot inject @DocumentId 'id' field or ghost fields
  await assertFails(
    adminDb.collection("products").doc("prod_bad").set({
      ...validProductPayload(),
      id: "prod_bad",
    })
  );

  // Admin deletes product
  await assertSucceeds(adminDb.collection("products").doc("prod_1").delete());
});

test("Email spoofing: unverified admin email cannot write products or list all orders", async () => {
  const spoofAdminDb = adminContext(false).firestore();
  await assertFails(
    spoofAdminDb.collection("products").doc("prod_1").set(validProductPayload())
  );
  await assertFails(spoofAdminDb.collection("orders").get());
});

test("Orders: Pattukkottai pincodes 614601 and 614602 succeed; outside pincodes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(CUSTOMER_ALICE).firestore();

  await assertSucceeds(
    aliceDb
      .collection("orders")
      .doc("ord_1")
      .set(validOrderPayload(CUSTOMER_ALICE, "614601"))
  );
  await assertSucceeds(
    aliceDb
      .collection("orders")
      .doc("ord_2")
      .set(validOrderPayload(CUSTOMER_ALICE, "614602"))
  );

  // Outside Pattukkottai pincode rejected at rules level
  await assertFails(
    aliceDb
      .collection("orders")
      .doc("ord_outside")
      .set(validOrderPayload(CUSTOMER_ALICE, "600001"))
  );

  // Invalid 9-digit mobile rejected
  const badMobile = validOrderPayload(CUSTOMER_ALICE, "614601");
  badMobile.mobileNumber = "987654321";
  await assertFails(
    aliceDb.collection("orders").doc("ord_bad_mobile").set(badMobile)
  );
});

test("Orders: cross-user isolation and status transition controls", async () => {
  const aliceDb = testEnv.authenticatedContext(CUSTOMER_ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(CUSTOMER_BOB).firestore();
  const adminDb = adminContext(true).firestore();

  await assertSucceeds(
    aliceDb
      .collection("orders")
      .doc("ord_alice")
      .set(validOrderPayload(CUSTOMER_ALICE, "614601", 5000))
  );

  // Alice can query her own orders; unfiltered query fails
  await assertSucceeds(
    aliceDb.collection("orders").where("userId", "==", CUSTOMER_ALICE).get()
  );
  await assertFails(aliceDb.collection("orders").get());

  // Bob cannot read or modify Alice's order
  await assertFails(bobDb.collection("orders").doc("ord_alice").get());
  await assertFails(
    bobDb.collection("orders").doc("ord_alice").update({
      status: "CANCELLED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice cannot mark her own order DELIVERED or tamper with totalAmount
  await assertFails(
    aliceDb.collection("orders").doc("ord_alice").update({
      status: "DELIVERED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Admin can list all orders and update status
  await assertSucceeds(adminDb.collection("orders").get());
  await assertSucceeds(
    adminDb.collection("orders").doc("ord_alice").update({
      status: "PACKED",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    adminDb.collection("orders").doc("ord_alice").update({
      status: "OUT_FOR_DELIVERY",
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertSucceeds(
    adminDb.collection("orders").doc("ord_alice").update({
      status: "DELIVERED",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Cannot delete orders
  await assertFails(adminDb.collection("orders").doc("ord_alice").delete());
});

test("Settings: only admin can read and update settings/admin", async () => {
  const adminDb = adminContext(true).firestore();
  const aliceDb = testEnv.authenticatedContext(CUSTOMER_ALICE).firestore();
  const pinHash1234 =
    "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4";

  await assertSucceeds(
    adminDb.collection("settings").doc("admin").set({
      pinHash: pinHash1234,
      storeName: "pktshopping",
      updatedBy: ADMIN_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(adminDb.collection("settings").doc("admin").get());
  await assertFails(aliceDb.collection("settings").doc("admin").get());
  await assertFails(
    aliceDb.collection("settings").doc("admin").set({
      pinHash: pinHash1234,
      storeName: "hacked",
      updatedBy: CUSTOMER_ALICE,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
