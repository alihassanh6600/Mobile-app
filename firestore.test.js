const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_1";
const ADMIN_EMAIL = "ahgaming0011@gmail.com";
const ADMIN2_UID = "admin_uid_2";
const ADMIN2_EMAIL = "karmawalamobile@gmail.com";
const OLD_ADMIN_UID = "old_admin_uid";
const OLD_ADMIN_EMAIL = "aligrajput009@gmail.com";
const STAFF_UID = "staff_uid_1";
const STAFF_EMAIL = "ali.staff.shop@gmail.com";
const STAFF_KEY = "ali_dot_staff_dot_shop_at_gmail_dot_com";
const STAFF2_UID = "staff_uid_2";
const STAFF2_EMAIL = "sara.sales@gmail.com";
const STAFF2_KEY = "sara_dot_sales_at_gmail_dot_com";
const UNAUTH_EMAIL = "hacker.joe@gmail.com";
const UNAUTH_KEY = "hacker_dot_joe_at_gmail_dot_com";
const UNAUTH_UID = "hacker_uid_9";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminCtx(uid = ADMIN_UID, email = ADMIN_EMAIL) {
  return testEnv.authenticatedContext(uid, {
    email,
    email_verified: true,
  });
}

function unverifiedAdminCtx() {
  return testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: false,
  });
}

function staffCtx(uid = STAFF_UID, email = STAFF_EMAIL) {
  return testEnv.authenticatedContext(uid, {
    email,
    email_verified: true,
  });
}

function pastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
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

async function seedAuthorizedStaff(db, key, email, fullName, uid = "", status = "pending", active = true) {
  await db.collection("authorizedStaff").doc(key).set({
    email,
    fullName,
    status,
    active,
    linkedUid: uid,
    addedByUid: ADMIN_UID,
    createdAt: pastDate(10000),
    updatedAt: pastDate(10000),
  });
}

async function seedAvailablePhone(db, invId = "MOB-1001", imei = "356938035643809", purchaseCost = 25000) {
  const ts = pastDate(10000);
  await db.collection("imeiIndex").doc(imei).set({
    imei,
    inventoryId: invId,
    createdByUid: ADMIN_UID,
    createdAt: ts,
  });
  await db.collection("inventory").doc(invId).set({
    brand: "Samsung",
    model: "Galaxy A55",
    imei,
    purchaseCost,
    status: "available",
    createdByUid: ADMIN_UID,
    createdAt: ts,
    updatedAt: ts,
  });
}

function baseBill(overrides = {}) {
  const ts = pastDate(1000);
  return {
    category: "electricity",
    company: "LESCO",
    consumerNumber: "09123456789012",
    consumerId: "",
    name: "",
    amount: 8500,
    date: "2026-12-31",
    paymentStatus: "UNPAID",
    transactionId: "",
    paymentDate: "",
    paidBy: "",
    paidByName: "",
    createdBy: STAFF_UID,
    createdByName: "Ali Raza",
    createdByEmail: STAFF_EMAIL,
    createdByRole: "staff",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

test("Both new Admin accounts have identical full access; old Admin is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await seedAvailablePhone(ctx.firestore(), "MOB-9001", "356938035643809", 45000);
    await ctx.firestore().collection("bills").doc("BILL-ADM-1").set(baseBill());
  });

  const admin1Db = adminCtx(ADMIN_UID, ADMIN_EMAIL).firestore();
  const admin2Db = adminCtx(ADMIN2_UID, ADMIN2_EMAIL).firestore();
  const oldAdminDb = adminCtx(OLD_ADMIN_UID, OLD_ADMIN_EMAIL).firestore();

  // Admin 1 (ahgaming0011@gmail.com) full access
  await assertSucceeds(admin1Db.collection("inventory").get());
  await assertSucceeds(admin1Db.collection("sales").get());
  await assertSucceeds(admin1Db.collection("saleFinancials").get());
  await assertSucceeds(admin1Db.collection("customers").get());
  await assertSucceeds(admin1Db.collection("bills").get());
  await assertSucceeds(admin1Db.collection("authorizedStaff").get());

  // Admin 2 (karmawalamobile@gmail.com) identical full access
  await assertSucceeds(admin2Db.collection("inventory").get());
  await assertSucceeds(admin2Db.collection("sales").get());
  await assertSucceeds(admin2Db.collection("saleFinancials").get());
  await assertSucceeds(admin2Db.collection("customers").get());
  await assertSucceeds(admin2Db.collection("bills").get());
  await assertSucceeds(admin2Db.collection("authorizedStaff").get());
  await assertSucceeds(admin2Db.collection("bills").doc("BILL-ADM-1").update({
    paymentStatus: "PAID",
    transactionId: "TXN-2002",
    paymentDate: "2026-12-24",
    paidBy: ADMIN2_UID,
    paidByName: "Admin 2",
    updatedAt: pastDate(200),
  }));

  // Old Admin (aligrajput009@gmail.com) MUST be denied all Admin privileges
  await assertFails(oldAdminDb.collection("inventory").get());
  await assertFails(oldAdminDb.collection("sales").get());
  await assertFails(oldAdminDb.collection("saleFinancials").get());
  await assertFails(oldAdminDb.collection("customers").get());
  await assertFails(oldAdminDb.collection("bills").get());
  await assertFails(oldAdminDb.collection("authorizedStaff").get());
  await assertFails(oldAdminDb.collection("bills").doc("BILL-ADM-1").update({
    paymentStatus: "UNPAID",
    transactionId: "",
    paymentDate: "",
    paidBy: "",
    paidByName: "",
    updatedAt: pastDate(100),
  }));
});

test("Unauthenticated & unverified email spoofing blocked", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("inventory").get());
  await assertFails(unauthDb.collection("sales").get());
  await assertFails(unauthDb.collection("saleFinancials").get());
  await assertFails(unauthDb.collection("bills").get());

  // Email spoofing with email_verified = false must fail
  const spoofDb = unverifiedAdminCtx().firestore();
  await assertFails(spoofDb.collection("inventory").get());
  await assertFails(spoofDb.collection("saleFinancials").get());
  await assertFails(spoofDb.collection("bills").get());
});

test("Admin can add authorized staff; unauthorized Gmail cannot self-register or escalate to admin", async () => {
  const aDb = adminCtx().firestore();
  const ts = pastDate(2000);

  await assertSucceeds(
    aDb.collection("authorizedStaff").doc(STAFF_KEY).set({
      email: STAFF_EMAIL,
      fullName: "Ali Raza",
      status: "pending",
      active: true,
      linkedUid: "",
      addedByUid: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Unauthorized Gmail cannot read another staff slot or self-register
  const hackerDb = staffCtx(UNAUTH_UID, UNAUTH_EMAIL).firestore();
  await assertFails(hackerDb.collection("authorizedStaff").doc(UNAUTH_KEY).set({
    email: UNAUTH_EMAIL,
    fullName: "Hacker",
    status: "active",
    active: true,
    linkedUid: UNAUTH_UID,
    addedByUid: UNAUTH_UID,
    createdAt: ts,
    updatedAt: ts,
  }));
  await assertFails(hackerDb.collection("users").doc(UNAUTH_UID).set({
    userId: UNAUTH_UID,
    email: UNAUTH_EMAIL,
    fullName: "Hacker Admin",
    role: "admin",
    active: true,
    createdAt: ts,
    updatedAt: ts,
  }));

  // Authorized staff completes one-time registration atomically
  const sDb = staffCtx().firestore();
  await assertSucceeds(sDb.collection("authorizedStaff").doc(STAFF_KEY).get());
  const regBatch = sDb.batch();
  regBatch.update(sDb.collection("authorizedStaff").doc(STAFF_KEY), {
    linkedUid: STAFF_UID,
    status: "active",
    fullName: "Ali Raza",
    updatedAt: pastDate(1000),
  });
  regBatch.set(sDb.collection("users").doc(STAFF_UID), {
    userId: STAFF_UID,
    email: STAFF_EMAIL,
    fullName: "Ali Raza",
    role: "staff",
    staffDocId: STAFF_KEY,
    active: true,
    createdAt: pastDate(1000),
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(regBatch.commit());

  // Cannot escalate role on own user profile
  await assertFails(sDb.collection("users").doc(STAFF_UID).update({
    role: "admin",
    updatedAt: pastDate(500),
  }));

  // Cannot register a second UID against the same authorized Gmail
  const secondClaimDb = staffCtx("other_uid_999", STAFF_EMAIL).firestore();
  await assertFails(secondClaimDb.collection("authorizedStaff").doc(STAFF_KEY).update({
    linkedUid: "other_uid_999",
    status: "active",
    fullName: "Hijacker",
    updatedAt: pastDate(500),
  }));
});

test("Admin adds mobile with atomic IMEI lock; duplicate IMEI fails; Staff cannot add or delete", async () => {
  const aDb = adminCtx().firestore();
  const sDb = staffCtx().firestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await seedAuthorizedStaff(ctx.firestore(), STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
  });

  const ts = pastDate(2000);
  const imei = "356938035643809";
  const addBatch = aDb.batch();
  addBatch.set(aDb.collection("imeiIndex").doc(imei), {
    imei,
    inventoryId: "MOB-1001",
    createdByUid: ADMIN_UID,
    createdAt: ts,
  });
  addBatch.set(aDb.collection("inventory").doc("MOB-1001"), {
    brand: "Samsung",
    model: "Galaxy A55",
    imei,
    purchaseCost: 25000,
    status: "available",
    createdByUid: ADMIN_UID,
    createdAt: ts,
    updatedAt: ts,
  });
  await assertSucceeds(addBatch.commit());

  // Duplicate IMEI fails
  const dupBatch = aDb.batch();
  dupBatch.set(aDb.collection("imeiIndex").doc(imei), {
    imei,
    inventoryId: "MOB-1002",
    createdByUid: ADMIN_UID,
    createdAt: pastDate(1000),
  });
  dupBatch.set(aDb.collection("inventory").doc("MOB-1002"), {
    brand: "Apple",
    model: "iPhone 15",
    imei,
    purchaseCost: 180000,
    status: "available",
    createdByUid: ADMIN_UID,
    createdAt: pastDate(1000),
    updatedAt: pastDate(1000),
  });
  await assertFails(dupBatch.commit());

  // Staff can query available inventory, NOT unfiltered all inventory
  await assertSucceeds(sDb.collection("inventory").where("status", "==", "available").get());
  await assertFails(sDb.collection("inventory").get());

  // Staff cannot add, edit purchaseCost, or delete inventory
  await assertFails(sDb.collection("inventory").doc("MOB-1001").update({
    purchaseCost: 1000,
    updatedAt: pastDate(500),
  }));
  await assertFails(sDb.collection("inventory").doc("MOB-1001").delete());
});

test("Atomic staff sale records sale, financials & customer; Staff blocked from reading sales/customers", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
    await seedAuthorizedStaff(db, STAFF2_KEY, STAFF2_EMAIL, "Sara Khan", STAFF2_UID, "active", true);
    await seedAvailablePhone(db, "MOB-1001", "356938035643809", 2500);
  });

  const sDb = staffCtx().firestore();
  const s2Db = staffCtx(STAFF2_UID, STAFF2_EMAIL).firestore();
  const aDb = adminCtx().firestore();
  const ts = pastDate(1000);

  const saleBatch = sDb.batch();
  saleBatch.update(sDb.collection("inventory").doc("MOB-1001"), {
    status: "sold",
    soldSaleId: "MOB-1001",
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldAt: ts,
    updatedAt: ts,
  });
  saleBatch.set(sDb.collection("sales").doc("MOB-1001"), {
    inventoryId: "MOB-1001",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643809",
    customerName: "Usman Tariq",
    salePrice: 3000,
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldByName: "Ali Raza",
    soldByRole: "staff",
    saleDateKey: "2026-12-24",
    saleDate: ts,
  });
  saleBatch.set(sDb.collection("saleFinancials").doc("MOB-1001"), {
    saleId: "MOB-1001",
    inventoryId: "MOB-1001",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643809",
    customerName: "Usman Tariq",
    purchaseCost: 2500,
    salePrice: 3000,
    grossProfit: 500,
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldByName: "Ali Raza",
    soldByRole: "staff",
    saleDateKey: "2026-12-24",
    saleDate: ts,
  });
  saleBatch.set(sDb.collection("customers").doc("MOB-1001"), {
    customerName: "Usman Tariq",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643809",
    salePrice: 3000,
    saleId: "MOB-1001",
    inventoryId: "MOB-1001",
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldByName: "Ali Raza",
    soldByRole: "staff",
    saleDate: ts,
  });
  await assertSucceeds(saleBatch.commit());

  // Duplicate sale attempt MUST fail
  const doubleSaleBatch = s2Db.batch();
  doubleSaleBatch.update(s2Db.collection("inventory").doc("MOB-1001"), {
    status: "sold",
    soldSaleId: "MOB-1001",
    soldByUid: STAFF2_UID,
    soldByEmail: STAFF2_EMAIL,
    soldAt: pastDate(500),
    updatedAt: pastDate(500),
  });
  await assertFails(doubleSaleBatch.commit());

  // Staff CANNOT read sales, saleFinancials, or customers (even their own!)
  await assertFails(sDb.collection("sales").where("soldByUid", "==", STAFF_UID).get());
  await assertFails(sDb.collection("sales").doc("MOB-1001").get());
  await assertFails(sDb.collection("customers").where("soldByUid", "==", STAFF_UID).get());
  await assertFails(sDb.collection("customers").doc("MOB-1001").get());
  await assertFails(sDb.collection("sales").get());
  await assertFails(s2Db.collection("sales").doc("MOB-1001").get());
  await assertFails(s2Db.collection("customers").doc("MOB-1001").get());
  await assertFails(sDb.collection("saleFinancials").get());
  await assertFails(sDb.collection("saleFinancials").doc("MOB-1001").get());

  // Admin retains full read access
  await assertSucceeds(aDb.collection("sales").get());
  await assertSucceeds(aDb.collection("customers").get());
  await assertSucceeds(aDb.collection("saleFinancials").get());
  await assertSucceeds(aDb.collection("inventory").get());
});

test("Bills payment lifecycle: new bills start UNPAID; only Admin marks PAID/UNPAID; optional txn ID", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
    await seedAuthorizedStaff(db, STAFF2_KEY, STAFF2_EMAIL, "Sara Khan", STAFF2_UID, "active", true);
  });

  const aDb = adminCtx().firestore();
  const sDb = staffCtx().firestore();
  const s2Db = staffCtx(STAFF2_UID, STAFF2_EMAIL).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Unauthenticated cannot create or read bills
  await assertFails(unauthDb.collection("bills").get());
  await assertFails(unauthDb.collection("bills").doc("BILL-1").set(baseBill()));

  // Staff CANNOT create a bill pre-marked as PAID
  await assertFails(sDb.collection("bills").doc("BILL-CHEAT").set(baseBill({
    paymentStatus: "PAID",
    paymentDate: "2026-12-24",
    paidBy: STAFF_UID,
  })));

  // Active Staff 1 & 2 create Electricity, Gas, and Loan bills starting UNPAID
  await assertSucceeds(sDb.collection("bills").doc("BILL-ELEC-1").set(baseBill()));
  await assertSucceeds(s2Db.collection("bills").doc("BILL-GAS-1").set(baseBill({
    category: "gas",
    company: "SNGPL",
    consumerNumber: "5544332211",
    amount: 3200,
    date: "2026-12-28",
    createdBy: STAFF2_UID,
    createdByName: "Sara Khan",
    createdByEmail: STAFF2_EMAIL,
  })));
  await assertSucceeds(sDb.collection("bills").doc("BILL-LOAN-1").set(baseBill({
    category: "loan",
    company: "KASHF",
    consumerNumber: "",
    consumerId: "KSH-7788",
    name: "Bilal Ahmed",
    amount: 12000,
    date: "2026-12-24",
  })));

  // Invalid loan bill (missing name) rejected
  await assertFails(sDb.collection("bills").doc("BILL-BAD-1").set(baseBill({
    category: "loan",
    company: "FINCA",
    consumerNumber: "",
    consumerId: "FN-123",
    name: "",
    amount: 5000,
    date: "2026-12-24",
  })));

  // Shared bill visibility: ALL active staff see Admin and other staff bills immediately
  await assertSucceeds(sDb.collection("bills").get());
  await assertSucceeds(sDb.collection("bills").doc("BILL-GAS-1").get());
  await assertSucceeds(s2Db.collection("bills").doc("BILL-ELEC-1").get());
  await assertSucceeds(sDb.collection("bills").where("paymentStatus", "==", "UNPAID").get());

  // Staff CANNOT change paymentStatus, transactionId, paymentDate, amount, or delete
  await assertFails(sDb.collection("bills").doc("BILL-ELEC-1").update({
    paymentStatus: "PAID",
    paymentDate: "2026-12-24",
    paidBy: STAFF_UID,
    updatedAt: pastDate(500),
  }));
  await assertFails(sDb.collection("bills").doc("BILL-ELEC-1").update({
    amount: 1,
    updatedAt: pastDate(500),
  }));
  await assertFails(sDb.collection("bills").doc("BILL-ELEC-1").delete());

  // Admin marks Electricity bill PAID WITH Transaction ID -> ALL staff see PAID status immediately
  await assertSucceeds(aDb.collection("bills").doc("BILL-ELEC-1").update({
    paymentStatus: "PAID",
    transactionId: "JAZZCASH-987654",
    paymentDate: "2026-12-24",
    paidBy: ADMIN_UID,
    paidByName: "Admin 1",
    updatedAt: pastDate(400),
  }));
  const paidCheck = await assertSucceeds(s2Db.collection("bills").doc("BILL-ELEC-1").get());
  if (!paidCheck.exists || paidCheck.data().paymentStatus !== "PAID") {
    throw new Error("Staff 2 did not see updated PAID status!");
  }
  await assertSucceeds(sDb.collection("bills").where("paymentStatus", "==", "PAID").get());

  // Admin marks Gas bill PAID WITHOUT Transaction ID (optional!)
  await assertSucceeds(aDb.collection("bills").doc("BILL-GAS-1").update({
    paymentStatus: "PAID",
    transactionId: "",
    paymentDate: "2026-12-24",
    paidBy: ADMIN_UID,
    paidByName: "Admin 1",
    updatedAt: pastDate(350),
  }));

  // Admin reopens PAID bill back to UNPAID
  await assertSucceeds(aDb.collection("bills").doc("BILL-ELEC-1").update({
    paymentStatus: "UNPAID",
    transactionId: "",
    paymentDate: "",
    paidBy: "",
    paidByName: "",
    updatedAt: pastDate(300),
  }));

  // Admin marks PAID without a paymentDate -> rejected
  await assertFails(aDb.collection("bills").doc("BILL-LOAN-1").update({
    paymentStatus: "PAID",
    paymentDate: "",
    paidBy: ADMIN_UID,
    updatedAt: pastDate(250),
  }));

  // Even if an old settings/shop_config had 'own' or 'none', shared bills remain readable by active Staff
  await assertSucceeds(aDb.collection("settings").doc("shop_config").set({
    shopName: "Mobile Shop",
    currency: "PKR",
    lowStockThreshold: 5,
    staffBillViewPolicy: "own",
    updatedAt: pastDate(200),
  }));
  await assertSucceeds(sDb.collection("bills").get());
  await assertSucceeds(sDb.collection("bills").doc("BILL-GAS-1").get());
  await assertFails(sDb.collection("bills").doc("BILL-GAS-1").delete());

  // Admin can view, edit, and delete any bill
  await assertSucceeds(aDb.collection("bills").get());
  await assertSucceeds(aDb.collection("bills").doc("BILL-GAS-1").delete());
});

test("Tampered grossProfit or purchaseCost in saleFinancials is rejected", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
    await seedAvailablePhone(db, "MOB-2001", "356938035643810", 2500);
  });

  const sDb = staffCtx().firestore();
  const ts = pastDate(1000);
  const badBatch = sDb.batch();
  badBatch.update(sDb.collection("inventory").doc("MOB-2001"), {
    status: "sold",
    soldSaleId: "MOB-2001",
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldAt: ts,
    updatedAt: ts,
  });
  badBatch.set(sDb.collection("sales").doc("MOB-2001"), {
    inventoryId: "MOB-2001",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643810",
    customerName: "Test Buyer",
    salePrice: 3000,
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldByName: "Ali Raza",
    soldByRole: "staff",
    saleDateKey: "2026-12-24",
    saleDate: ts,
  });
  badBatch.set(sDb.collection("saleFinancials").doc("MOB-2001"), {
    saleId: "MOB-2001",
    inventoryId: "MOB-2001",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643810",
    customerName: "Test Buyer",
    purchaseCost: 2500,
    salePrice: 3000,
    grossProfit: 9999,
    soldByUid: STAFF_UID,
    soldByEmail: STAFF_EMAIL,
    soldByName: "Ali Raza",
    soldByRole: "staff",
    saleDateKey: "2026-12-24",
    saleDate: ts,
  });
  await assertFails(badBatch.commit());
});

test("Deactivating staff immediately revokes inventory access", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
    await seedAvailablePhone(db, "MOB-3001", "356938035643811", 5000);
  });

  const aDb = adminCtx().firestore();
  const sDb = staffCtx().firestore();

  await assertSucceeds(sDb.collection("inventory").where("status", "==", "available").get());

  await assertSucceeds(aDb.collection("authorizedStaff").doc(STAFF_KEY).update({
    active: false,
    status: "deactivated",
    updatedAt: pastDate(500),
  }));

  await assertFails(sDb.collection("inventory").where("status", "==", "available").get());
});

test("Multiple staff accounts (1st, 2nd, 3rd with + and dots) can be added, registered, deactivated, and reactivated", async () => {
  const aDb = adminCtx().firestore();
  const ts = pastDate(5000);
  const staffList = [
    {
      uid: "staff_multi_1",
      email: "first.staff@gmail.com",
      key: "first_dot_staff_at_gmail_dot_com",
      name: "First Staff",
    },
    {
      uid: "staff_multi_2",
      email: "second.sales.rep@gmail.com",
      key: "second_dot_sales_dot_rep_at_gmail_dot_com",
      name: "Second Staff",
    },
    {
      uid: "staff_multi_3",
      email: "third+shop@gmail.com",
      key: "third_plus_shop_at_gmail_dot_com",
      name: "Third Staff",
    },
  ];

  for (const s of staffList) {
    await assertSucceeds(
      aDb.collection("authorizedStaff").doc(s.key).set({
        email: s.email,
        fullName: s.name,
        status: "pending",
        active: true,
        linkedUid: "",
        addedByUid: ADMIN_UID,
        createdAt: ts,
        updatedAt: ts,
      })
    );
  }

  // Register all 3 staff accounts atomically
  for (const s of staffList) {
    const db = staffCtx(s.uid, s.email).firestore();
    const batch = db.batch();
    batch.update(db.collection("authorizedStaff").doc(s.key), {
      linkedUid: s.uid,
      status: "active",
      fullName: s.name,
      updatedAt: pastDate(3000),
    });
    batch.set(db.collection("users").doc(s.uid), {
      userId: s.uid,
      email: s.email,
      fullName: s.name,
      role: "staff",
      staffDocId: s.key,
      active: true,
      createdAt: pastDate(3000),
      updatedAt: pastDate(3000),
    });
    await assertSucceeds(batch.commit());
  }

  // Admin deactivates and reactivates 2nd & 3rd staff independently
  for (const s of [staffList[1], staffList[2]]) {
    await assertSucceeds(
      aDb.collection("authorizedStaff").doc(s.key).update({
        active: false,
        status: "deactivated",
        updatedAt: pastDate(2000),
      })
    );
    await assertFails(
      staffCtx(s.uid, s.email).firestore().collection("bills").where("createdBy", "==", s.uid).get()
    );
    await assertSucceeds(
      aDb.collection("authorizedStaff").doc(s.key).update({
        active: true,
        status: "active",
        updatedAt: pastDate(1000),
      })
    );
  }

  // Admin can also toggle a pending staff doc that has NO /users/{uid} profile yet
  await assertSucceeds(
    aDb.collection("authorizedStaff").doc("pending_dot_only_at_gmail_dot_com").set({
      email: "pending.only@gmail.com",
      fullName: "Pending Only",
      status: "pending",
      active: true,
      linkedUid: "",
      addedByUid: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aDb.collection("authorizedStaff").doc("pending_dot_only_at_gmail_dot_com").update({
      active: false,
      status: "deactivated",
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    aDb.collection("authorizedStaff").doc("pending_dot_only_at_gmail_dot_com").update({
      active: true,
      status: "pending",
      updatedAt: pastDate(200),
    })
  );
});

test("Admin atomic sold-mobile deletion cleans linked records, writes immutable audit log, and protects unrelated records", async () => {
  const ts = pastDate(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);

    // Seed two sold mobiles: MOB-DEL-1 (to delete) and MOB-KEEP-2 (unrelated, must stay untouched)
    for (const m of [
      { id: "MOB-DEL-1", imei: "356938035643809", cost: 40000, price: 47000, buyer: "Usman" },
      { id: "MOB-KEEP-2", imei: "490154203237518", cost: 50000, price: 58000, buyer: "Bilal" },
    ]) {
      await db.collection("imeiIndex").doc(m.imei).set({
        imei: m.imei,
        inventoryId: m.id,
        createdByUid: ADMIN_UID,
        createdAt: ts,
      });
      await db.collection("inventory").doc(m.id).set({
        brand: "Samsung",
        model: "Galaxy A55",
        imei: m.imei,
        purchaseCost: m.cost,
        status: "sold",
        createdByUid: ADMIN_UID,
        soldSaleId: m.id,
        soldByUid: STAFF_UID,
        soldByEmail: STAFF_EMAIL,
        soldAt: ts,
        createdAt: ts,
        updatedAt: ts,
      });
      await db.collection("sales").doc(m.id).set({
        inventoryId: m.id,
        brand: "Samsung",
        model: "Galaxy A55",
        imei: m.imei,
        customerName: m.buyer,
        salePrice: m.price,
        soldByUid: STAFF_UID,
        soldByEmail: STAFF_EMAIL,
        soldByName: "Ali Raza",
        soldByRole: "staff",
        saleDateKey: "2026-12-24",
        saleDate: ts,
      });
      await db.collection("saleFinancials").doc(m.id).set({
        saleId: m.id,
        inventoryId: m.id,
        brand: "Samsung",
        model: "Galaxy A55",
        imei: m.imei,
        customerName: m.buyer,
        purchaseCost: m.cost,
        salePrice: m.price,
        grossProfit: m.price - m.cost,
        soldByUid: STAFF_UID,
        soldByEmail: STAFF_EMAIL,
        soldByName: "Ali Raza",
        soldByRole: "staff",
        saleDateKey: "2026-12-24",
        saleDate: ts,
      });
      await db.collection("customers").doc(m.id).set({
        customerName: m.buyer,
        brand: "Samsung",
        model: "Galaxy A55",
        imei: m.imei,
        salePrice: m.price,
        saleId: m.id,
        inventoryId: m.id,
        soldByUid: STAFF_UID,
        soldByEmail: STAFF_EMAIL,
        soldByName: "Ali Raza",
        soldByRole: "staff",
        saleDate: ts,
      });
    }
  });

  const aDb = adminCtx().firestore();
  const sDb = staffCtx().firestore();

  // Staff CANNOT delete sold mobile or read audit logs
  await assertFails(sDb.collection("inventory").doc("MOB-DEL-1").delete());
  await assertFails(sDb.collection("sales").doc("MOB-DEL-1").delete());
  await assertFails(sDb.collection("saleFinancials").doc("MOB-DEL-1").delete());
  await assertFails(sDb.collection("deletedSalesAudit").get());

  // Admin CANNOT delete sold mobile without atomic deletedSalesAudit creation
  await assertFails(aDb.collection("inventory").doc("MOB-DEL-1").delete());

  // Admin atomic delete with mismatched deletedProfitAmount MUST fail
  const badAuditBatch = aDb.batch();
  badAuditBatch.set(aDb.collection("deletedSalesAudit").doc("MOB-DEL-1"), {
    inventoryId: "MOB-DEL-1",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643809",
    saleId: "MOB-DEL-1",
    customerName: "Usman",
    purchaseCost: 40000,
    salePrice: 47000,
    deletedProfitAmount: 1, // tampered
    deletedByUid: ADMIN_UID,
    deletedByEmail: ADMIN_EMAIL,
    deletedAt: pastDate(500),
  });
  badAuditBatch.delete(aDb.collection("inventory").doc("MOB-DEL-1"));
  badAuditBatch.delete(aDb.collection("imeiIndex").doc("356938035643809"));
  badAuditBatch.delete(aDb.collection("sales").doc("MOB-DEL-1"));
  badAuditBatch.delete(aDb.collection("saleFinancials").doc("MOB-DEL-1"));
  badAuditBatch.delete(aDb.collection("customers").doc("MOB-DEL-1"));
  await assertFails(badAuditBatch.commit());

  // Valid Admin atomic deletion succeeds
  const delBatch = aDb.batch();
  delBatch.set(aDb.collection("deletedSalesAudit").doc("MOB-DEL-1"), {
    inventoryId: "MOB-DEL-1",
    brand: "Samsung",
    model: "Galaxy A55",
    imei: "356938035643809",
    saleId: "MOB-DEL-1",
    customerName: "Usman",
    purchaseCost: 40000,
    salePrice: 47000,
    deletedProfitAmount: 7000,
    deletedByUid: ADMIN_UID,
    deletedByEmail: ADMIN_EMAIL,
    deletedAt: pastDate(400),
  });
  delBatch.delete(aDb.collection("inventory").doc("MOB-DEL-1"));
  delBatch.delete(aDb.collection("imeiIndex").doc("356938035643809"));
  delBatch.delete(aDb.collection("sales").doc("MOB-DEL-1"));
  delBatch.delete(aDb.collection("saleFinancials").doc("MOB-DEL-1"));
  delBatch.delete(aDb.collection("customers").doc("MOB-DEL-1"));
  await assertSucceeds(delBatch.commit());

  // Admin can read audit log, CANNOT update or delete it (immutable)
  await assertSucceeds(aDb.collection("deletedSalesAudit").doc("MOB-DEL-1").get());
  await assertFails(aDb.collection("deletedSalesAudit").doc("MOB-DEL-1").update({ deletedProfitAmount: 0 }));
  await assertFails(aDb.collection("deletedSalesAudit").doc("MOB-DEL-1").delete());

  // Staff still blocked from audit log
  await assertFails(sDb.collection("deletedSalesAudit").doc("MOB-DEL-1").get());

  // Unrelated sold mobile MOB-KEEP-2 stays intact
  const keepSnap = await assertSucceeds(aDb.collection("saleFinancials").doc("MOB-KEEP-2").get());
  if (!keepSnap.exists || keepSnap.data().grossProfit !== 8000) {
    throw new Error("Unrelated sale record was affected!");
  }
});

test("aligrajput009@gmail.com activates cleanly as Staff even with a pre-existing former-admin /users/{uid} doc or unlinked active status", async () => {
  const TARGET_EMAIL = "aligrajput009@gmail.com";
  const TARGET_KEY = "aligrajput009_at_gmail_dot_com";
  const TARGET_UID = "ali_staff_uid_009";
  const aDb = adminCtx().firestore();
  const aliDb = staffCtx(TARGET_UID, TARGET_EMAIL).firestore();
  const ts = pastDate(10000);

  // Simulate pre-existing /users/{uid} profile with old role: "admin" from before removal from ADMIN_EMAILS
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(TARGET_UID).set({
      userId: TARGET_UID,
      email: TARGET_EMAIL,
      fullName: "Ali Old Admin",
      role: "admin",
      active: true,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  // Admin authorizes aligrajput009@gmail.com as Staff
  await assertSucceeds(
    aDb.collection("authorizedStaff").doc(TARGET_KEY).set({
      email: TARGET_EMAIL,
      fullName: "Ali Staff",
      status: "pending",
      active: true,
      linkedUid: "",
      addedByUid: ADMIN_UID,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Even if Admin prematurely flips unlinked record to status: "active" with linkedUid: "", registration still works!
  await assertSucceeds(
    aDb.collection("authorizedStaff").doc(TARGET_KEY).update({
      status: "active",
      active: true,
      updatedAt: pastDate(8000),
    })
  );

  // aligrajput009@gmail.com atomically links authorizedStaff AND transitions existing /users/{uid} to role: "staff"
  const regBatch = aliDb.batch();
  regBatch.update(aliDb.collection("authorizedStaff").doc(TARGET_KEY), {
    linkedUid: TARGET_UID,
    status: "active",
    fullName: "Ali Staff",
    updatedAt: pastDate(5000),
  });
  regBatch.update(aliDb.collection("users").doc(TARGET_UID), {
    fullName: "Ali Staff",
    role: "staff",
    staffDocId: TARGET_KEY,
    active: true,
    updatedAt: pastDate(5000),
  });
  await assertSucceeds(regBatch.commit());

  // Confirm active Staff CAN read shared inventory and bills, CANNOT read Admin-only sales/profit
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await seedAvailablePhone(ctx.firestore(), "MOB-ALI-1", "356938035643809", 45000);
    await ctx.firestore().collection("bills").doc("BILL-ALI-1").set(baseBill({
      createdBy: ADMIN_UID,
      createdByEmail: ADMIN_EMAIL,
      createdByRole: "admin",
    }));
  });
  await assertSucceeds(aliDb.collection("inventory").where("status", "==", "available").get());
  await assertSucceeds(aliDb.collection("bills").get());
  await assertFails(aliDb.collection("sales").get());
  await assertFails(aliDb.collection("saleFinancials").get());
  await assertFails(aliDb.collection("bills").doc("BILL-ALI-1").update({
    paymentStatus: "PAID",
    paymentDate: "2026-12-25",
    paidBy: TARGET_UID,
    updatedAt: pastDate(1000),
  }));
});

test("Shared Inventory and Bills synchronize across 20 active Staff accounts with strict Staff payment denial", async () => {
  const aDb = adminCtx().firestore();
  const ts = pastDate(8000);

  // Seed 20 active staff accounts directly to verify scale cleanly
  const staffAccounts = Array.from({ length: 20 }, (_, idx) => {
    const num = idx + 1;
    const email = `staff${num}@gmail.com`;
    return {
      uid: `staff_20_uid_${num}`,
      email,
      key: `staff${num}_at_gmail_dot_com`,
      name: `Staff Member ${num}`,
    };
  });

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    for (const s of staffAccounts) {
      await seedAuthorizedStaff(db, s.key, s.email, s.name, s.uid, "active", true);
    }
  });

  // 1. Admin adds a mobile to shared inventory
  const imei = "356938035643809";
  const addMob = aDb.batch();
  addMob.set(aDb.collection("imeiIndex").doc(imei), {
    imei,
    inventoryId: "MOB-SHARED-20",
    createdByUid: ADMIN_UID,
    createdAt: ts,
  });
  addMob.set(aDb.collection("inventory").doc("MOB-SHARED-20"), {
    brand: "Samsung",
    model: "Galaxy S24",
    imei,
    purchaseCost: 185000,
    status: "available",
    createdByUid: ADMIN_UID,
    createdAt: ts,
    updatedAt: ts,
  });
  await assertSucceeds(addMob.commit());

  // 2. Admin adds an Electricity bill & a Gas bill
  await assertSucceeds(aDb.collection("bills").doc("BILL-ADMIN-ELEC").set(baseBill({
    category: "electricity",
    company: "MEPCO",
    consumerNumber: "02155350290600",
    amount: 3826,
    date: "2026-12-28",
    createdBy: ADMIN_UID,
    createdByName: "Shop Admin",
    createdByEmail: ADMIN_EMAIL,
    createdByRole: "admin",
  })));
  await assertSucceeds(aDb.collection("bills").doc("BILL-ADMIN-GAS").set(baseBill({
    category: "gas",
    company: "SNGPL",
    consumerNumber: "99499957514",
    amount: 1580,
    date: "2027-01-05",
    createdBy: ADMIN_UID,
    createdByName: "Shop Admin",
    createdByEmail: ADMIN_EMAIL,
    createdByRole: "admin",
  })));

  // 3. Staff #1 adds a bill (starts UNPAID)
  const staff1 = staffAccounts[0];
  await assertSucceeds(staffCtx(staff1.uid, staff1.email).firestore().collection("bills").doc("BILL-STAFF1-ELEC").set(baseBill({
    category: "electricity",
    company: "LESCO",
    consumerNumber: "09123456789012",
    amount: 4200,
    date: "2026-12-30",
    createdBy: staff1.uid,
    createdByName: staff1.name,
    createdByEmail: staff1.email,
    createdByRole: "staff",
  })));

  // 4. All 20 staff accounts see Admin's mobile + all 3 bills (UNPAID)
  for (const s of staffAccounts) {
    const db = staffCtx(s.uid, s.email).firestore();
    const invSnap = await assertSucceeds(db.collection("inventory").where("status", "==", "available").get());
    if (!invSnap.docs.some((d) => d.id === "MOB-SHARED-20")) {
      throw new Error(`Staff ${s.email} missing shared Admin inventory`);
    }
    const billsSnap = await assertSucceeds(db.collection("bills").get());
    const ids = new Set(billsSnap.docs.map((d) => d.id));
    if (!ids.has("BILL-ADMIN-ELEC") || !ids.has("BILL-ADMIN-GAS") || !ids.has("BILL-STAFF1-ELEC")) {
      throw new Error(`Staff ${s.email} missing shared bills`);
    }
    const unpaidSnap = await assertSucceeds(db.collection("bills").where("paymentStatus", "==", "UNPAID").get());
    if (unpaidSnap.size !== 3) {
      throw new Error(`Staff ${s.email} expected 3 UNPAID bills, got ${unpaidSnap.size}`);
    }
  }

  // 5. Staff #20 tries to pay Admin's bill -> REJECTED
  const staff20 = staffAccounts[19];
  await assertFails(staffCtx(staff20.uid, staff20.email).firestore().collection("bills").doc("BILL-ADMIN-ELEC").update({
    paymentStatus: "PAID",
    paymentDate: "2026-12-25",
    paidBy: staff20.uid,
    updatedAt: pastDate(500),
  }));

  // 6. Admin pays MEPCO bill -> ALL 20 staff immediately see PAID status and bill remains visible
  await assertSucceeds(aDb.collection("bills").doc("BILL-ADMIN-ELEC").update({
    paymentStatus: "PAID",
    transactionId: "TXN-20STAFF-OK",
    paymentDate: "2026-12-25",
    paidBy: ADMIN_UID,
    paidByName: "Shop Admin",
    updatedAt: pastDate(400),
  }));

  for (const s of staffAccounts) {
    const db = staffCtx(s.uid, s.email).firestore();
    const paidSnap = await assertSucceeds(db.collection("bills").where("paymentStatus", "==", "PAID").get());
    if (paidSnap.size !== 1 || paidSnap.docs[0].id !== "BILL-ADMIN-ELEC") {
      throw new Error(`Staff ${s.email} did not see PAID bill`);
    }
  }
});

test("Full 30-field app bill schema creates, syncs across staff, updates amount/selectedPayableAmount, and pays without rule expression overflow", async () => {
  const aDb = adminCtx().firestore();
  const s1Db = staffCtx(STAFF_UID, STAFF_EMAIL).firestore();
  const s2Db = staffCtx(STAFF2_UID, STAFF2_EMAIL).firestore();
  const ts = pastDate(5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await seedAuthorizedStaff(db, STAFF_KEY, STAFF_EMAIL, "Ali Raza", STAFF_UID, "active", true);
    await seedAuthorizedStaff(db, STAFF2_KEY, STAFF2_EMAIL, "Sara Khan", STAFF2_UID, "active", true);
  });

  const makeFullBill = (overrides = {}) => ({
    category: "electricity",
    company: "MEPCO",
    provider: "MEPCO",
    consumerNumber: "02155350290600",
    referenceNumber: "02155350290600",
    consumerId: "",
    name: "",
    amount: 3826,
    date: "2026-12-28",
    originalDueDate: "2026-12-28",
    firstLatePaymentDate: "2026-12-31",
    finalLatePaymentDate: "",
    payableWithinDueDate: 3826,
    firstLatePaymentAmount: 3887,
    finalLatePaymentAmount: 0,
    selectedPayableAmount: 3826,
    paymentStage: "WITHIN_DUE_DATE",
    billMonth: "DEC 2026",
    scanConfidence: "HIGH",
    paymentStatus: "UNPAID",
    transactionId: "",
    paymentDate: "",
    paidBy: "",
    paidByName: "",
    createdBy: ADMIN_UID,
    createdByName: "Shop Admin",
    createdByEmail: ADMIN_EMAIL,
    createdByRole: "admin",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  });

  // 1. Admin creates full 30-field bill -> all staff see it as UNPAID
  await assertSucceeds(aDb.collection("bills").doc("BILL-FULL-ADMIN").set(makeFullBill()));
  const s1SeeAdmin = await assertSucceeds(s1Db.collection("bills").doc("BILL-FULL-ADMIN").get());
  const s2SeeAdmin = await assertSucceeds(s2Db.collection("bills").doc("BILL-FULL-ADMIN").get());
  if (s1SeeAdmin.data().amount !== 3826 || s2SeeAdmin.data().paymentStatus !== "UNPAID") {
    throw new Error("Full Admin bill did not sync cleanly to all staff");
  }

  // 2. Staff creates full 30-field Gas bill -> Admin & other staff see it as UNPAID
  await assertSucceeds(s1Db.collection("bills").doc("BILL-FULL-STAFF").set(makeFullBill({
    category: "gas",
    company: "SNGPL",
    provider: "SNGPL",
    consumerNumber: "99499957514",
    referenceNumber: "",
    amount: 1580,
    date: "2027-01-05",
    originalDueDate: "2027-01-05",
    firstLatePaymentDate: "",
    payableWithinDueDate: 1580,
    firstLatePaymentAmount: 0,
    selectedPayableAmount: 1580,
    billMonth: "NOV 2026",
    createdBy: STAFF_UID,
    createdByName: "Ali Raza",
    createdByEmail: STAFF_EMAIL,
    createdByRole: "staff",
  })));
  await assertSucceeds(aDb.collection("bills").doc("BILL-FULL-STAFF").get());
  await assertSucceeds(s2Db.collection("bills").doc("BILL-FULL-STAFF").get());

  // 3. Staff cannot pay or edit full bill
  await assertFails(s1Db.collection("bills").doc("BILL-FULL-ADMIN").update({
    paymentStatus: "PAID",
    paymentDate: "2026-12-25",
    paidBy: STAFF_UID,
    updatedAt: pastDate(400),
  }));
  await assertFails(s2Db.collection("bills").doc("BILL-FULL-STAFF").update({
    amount: 1,
    selectedPayableAmount: 1,
    updatedAt: pastDate(400),
  }));

  // 4. Admin updates full bill fields (matching ShopRepository.updateBill()) -> no 1,000-expression overflow!
  await assertSucceeds(aDb.collection("bills").doc("BILL-FULL-ADMIN").update({
    category: "electricity",
    company: "MEPCO",
    provider: "MEPCO",
    consumerNumber: "02155350290601",
    referenceNumber: "02155350290601",
    consumerId: "",
    name: "",
    amount: 3947,
    selectedPayableAmount: 3947,
    date: "2026-12-28",
    paymentStatus: "PAID",
    transactionId: "EP-FULL-7788",
    paymentDate: "2026-12-25",
    paidBy: ADMIN_UID,
    paidByName: "Shop Admin",
    updatedAt: pastDate(300),
  }));

  // 5. All staff immediately see edited amount, selectedPayableAmount, referenceNumber & PAID status
  const updatedCheck = await assertSucceeds(s2Db.collection("bills").doc("BILL-FULL-ADMIN").get());
  if (
    updatedCheck.data().amount !== 3947 ||
    updatedCheck.data().selectedPayableAmount !== 3947 ||
    updatedCheck.data().referenceNumber !== "02155350290601" ||
    updatedCheck.data().paymentStatus !== "PAID"
  ) {
    throw new Error("Admin full-bill update fields did not sync accurately");
  }
});
