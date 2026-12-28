import * as admin from "firebase-admin";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import {
  addDays,
  evaluateMissedDay,
  GRID_SIZE,
  GridData,
  MAX_N,
  MIN_N,
  renderTemplate,
  todayIstDate,
  TOTAL_MULTIPLIER,
} from "./engine";

admin.initializeApp();

// Target the named database configured in Firebase Console / firebase_applet_config.xml
const DATABASE_ID = process.env.FIRESTORE_DATABASE_ID || "ai-studio-android-financia-acaecf84-33f9-49c4-b08d-8692276c0b59";
const REGION = "asia-south1";

function db() {
  return getFirestore(DATABASE_ID);
}

const DEFAULT_TEMPLATE = {
  subject: "Savings grid reset after missed day ({missed_date})",
  body: "Hi {name},\n\nYou missed recording a deposit on {missed_date}. Your 10×10 grid (n = ₹{n}) has been reset to Day 1.\n\nProgress cleared: {cells_lost} cells (total {amount_lost} recorded — no actual bank money was lost).\n\nRecord a deposit before midnight IST to rebuild your streak.",
  push: "Missed {missed_date}: {cells_lost} cells ({amount_lost}) cleared. Grid reset to Day 1.",
};

async function sendMissAlerts(
  uid: string,
  userData: FirebaseFirestore.DocumentData,
  missedDate: string,
  cellsLost: number,
  amountLost: number,
  n: number
): Promise<void> {
  const tpl = userData.missTemplate || DEFAULT_TEMPLATE;
  const name = userData.name || "Saver";
  const params = { name, missedDate, cellsLost, amountLost, n };

  const subject = renderTemplate(tpl.subject || DEFAULT_TEMPLATE.subject, params);
  const body = renderTemplate(tpl.body || DEFAULT_TEMPLATE.body, params);
  const push = renderTemplate(tpl.push || DEFAULT_TEMPLATE.push, params);

  const tokens: string[] = Array.isArray(userData.fcmTokens) ? userData.fcmTokens.filter(Boolean) : [];
  if (tokens.length > 0) {
    await admin.messaging().sendEachForMulticast({
      tokens,
      notification: { title: subject, body: push },
      data: { type: "MISS", missedDate, cellsLost: String(cellsLost), amountLost: String(amountLost) },
    });
  }

  // Firebase "Trigger Email" extension watches /mail collection using owner-configured SMTP secrets.
  if (userData.email) {
    await db().collection("mail").add({
      to: [userData.email],
      message: { subject, text: body },
      createdAt: FieldValue.serverTimestamp(),
      userId: uid,
    });
  }
}

export const createGrid = onCall({ region: REGION, enforceAppCheck: true }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const n = Number(request.data?.n);
  if (!Number.isInteger(n) || n < MIN_N || n > MAX_N) {
    throw new HttpsError("invalid-argument", `n must be an integer between ${MIN_N} and ${MAX_N}.`);
  }

  const todayIst = todayIstDate();
  const userRef = db().collection("users").doc(uid);
  const gridsRef = userRef.collection("grids");

  const gridId = await db().runTransaction(async (tx) => {
    const userSnap = await tx.get(userRef);
    const activeSnap = await tx.get(gridsRef.where("status", "==", "ACTIVE").limit(1));
    if (!activeSnap.empty) {
      throw new HttpsError("failed-precondition", "An active grid already exists. Use reloadGrid instead.");
    }
    const lastStrikeDate = userSnap.data()?.lastStrikeDate ?? null;
    const startDate = lastStrikeDate === todayIst ? addDays(todayIst, 1) : todayIst;
    const newRef = gridsRef.doc();
    tx.set(newRef, {
      n,
      status: "ACTIVE",
      startDate,
      struck: {},
      awaitingRestart: false,
      savedPngExported: false,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    return newRef.id;
  });

  return { gridId, total: TOTAL_MULTIPLIER * n };
});

export const reloadGrid = onCall({ region: REGION, enforceAppCheck: true }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const n = Number(request.data?.n);
  if (!Number.isInteger(n) || n < MIN_N || n > MAX_N) {
    throw new HttpsError("invalid-argument", `n must be an integer between ${MIN_N} and ${MAX_N}.`);
  }

  const todayIst = todayIstDate();
  const userRef = db().collection("users").doc(uid);
  const gridsRef = userRef.collection("grids");

  const newGridId = await db().runTransaction(async (tx) => {
    const userSnap = await tx.get(userRef);
    const activeSnap = await tx.get(gridsRef.where("status", "==", "ACTIVE"));
    activeSnap.forEach((doc) => {
      tx.update(doc.ref, { status: "DISCARDED", updatedAt: FieldValue.serverTimestamp() });
    });

    const lastStrikeDate = userSnap.data()?.lastStrikeDate ?? null;
    const startDate = lastStrikeDate === todayIst ? addDays(todayIst, 1) : todayIst;
    const newRef = gridsRef.doc();
    tx.set(newRef, {
      n,
      status: "ACTIVE",
      startDate,
      struck: {},
      awaitingRestart: false,
      savedPngExported: false,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.set(userRef.collection("events").doc(), {
      type: "RELOAD",
      amount: n,
      detail: `Grid reloaded with n=${n}, starts ${startDate} IST`,
      gridId: newRef.id,
      createdAt: FieldValue.serverTimestamp(),
    });
    return newRef.id;
  });

  return { gridId: newGridId };
});

export const recordDeposit = onCall({ region: REGION, enforceAppCheck: true }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const amount = Number(request.data?.amount);
  const requestId = String(request.data?.requestId || "").trim();
  if (!Number.isInteger(amount) || amount <= 0 || !requestId) {
    throw new HttpsError("invalid-argument", "Positive integer amount and requestId are required.");
  }

  const todayIst = todayIstDate();
  const userRef = db().collection("users").doc(uid);
  const gridsRef = userRef.collection("grids");

  const result = await db().runTransaction(async (tx) => {
    const userSnap = await tx.get(userRef);
    const userData = userSnap.data() || {};
    if (userData.lastProcessedRequestId === requestId) {
      return { status: "DUPLICATE" as const };
    }

    const activeSnap = await tx.get(gridsRef.where("status", "==", "ACTIVE").limit(1));
    if (activeSnap.empty) {
      throw new HttpsError("failed-precondition", "No active grid found.");
    }
    const gridDoc = activeSnap.docs[0];
    const grid = gridDoc.data() as GridData;

    // 1. Apply pending missed-day reset
    const miss = evaluateMissedDay(grid, todayIst);
    const workingGrid = miss.nextGrid;
    if (miss.wasReset) {
      tx.update(gridDoc.ref, {
        struck: workingGrid.struck,
        lastStrikeDate: workingGrid.lastStrikeDate ?? null,
        startDate: workingGrid.startDate,
        awaitingRestart: workingGrid.awaitingRestart,
        updatedAt: FieldValue.serverTimestamp(),
      });
      if (miss.shouldNotify && miss.missedDate) {
        tx.set(userRef.collection("events").doc(), {
          type: "MISS",
          amount: miss.amountLost,
          detail: `Missed ${miss.missedDate}: ${miss.cellsLost} cells cleared.`,
          gridId: gridDoc.id,
          createdAt: FieldValue.serverTimestamp(),
        });
      }
    }

    // 2. Starts tomorrow
    if (workingGrid.startDate > todayIst) {
      tx.set(userRef.collection("events").doc(), {
        type: "REJECT",
        amount,
        detail: `Grid starts tomorrow (${workingGrid.startDate}).`,
        requestId,
        gridId: gridDoc.id,
        createdAt: FieldValue.serverTimestamp(),
      });
      tx.update(userRef, { lastProcessedRequestId: requestId, updatedAt: FieldValue.serverTimestamp() });
      return { status: "REJECTED" as const, reason: "NOT_STARTED", miss, n: workingGrid.n };
    }

    // 3. Already struck today
    if (userData.lastStrikeDate === todayIst || workingGrid.lastStrikeDate === todayIst) {
      tx.set(userRef.collection("events").doc(), {
        type: "REJECT",
        amount,
        detail: `Already struck today (${todayIst}).`,
        requestId,
        gridId: gridDoc.id,
        createdAt: FieldValue.serverTimestamp(),
      });
      tx.update(userRef, { lastProcessedRequestId: requestId, updatedAt: FieldValue.serverTimestamp() });
      return { status: "REJECTED" as const, reason: "ALREADY_STRUCK_TODAY", miss, n: workingGrid.n };
    }

    // 4. Match open cell
    const cell = amount % workingGrid.n === 0 ? amount / workingGrid.n : -1;
    if (cell < 1 || cell > GRID_SIZE || workingGrid.struck[String(cell)]) {
      tx.set(userRef.collection("events").doc(), {
        type: "REJECT",
        amount,
        detail: `Invalid or already-struck amount (${amount}).`,
        requestId,
        gridId: gridDoc.id,
        createdAt: FieldValue.serverTimestamp(),
      });
      tx.update(userRef, { lastProcessedRequestId: requestId, updatedAt: FieldValue.serverTimestamp() });
      return { status: "REJECTED" as const, reason: "AMOUNT_NOT_FOUND_OR_USED", miss, n: workingGrid.n };
    }

    // 5. Strike cell
    const nextStruck = { ...workingGrid.struck, [String(cell)]: todayIst };
    const completed = Object.keys(nextStruck).length >= GRID_SIZE;
    tx.update(gridDoc.ref, {
      struck: nextStruck,
      lastStrikeDate: todayIst,
      awaitingRestart: false,
      status: completed ? "COMPLETED" : "ACTIVE",
      ...(completed ? { completedAt: FieldValue.serverTimestamp() } : {}),
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.update(userRef, {
      lastStrikeDate: todayIst,
      lastProcessedRequestId: requestId,
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.set(userRef.collection("events").doc(), {
      type: "STRIKE",
      amount,
      detail: `Cell ${cell} struck on ${todayIst}.`,
      requestId,
      gridId: gridDoc.id,
      createdAt: FieldValue.serverTimestamp(),
    });
    if (completed) {
      tx.set(userRef.collection("events").doc(), {
        type: "COMPLETE",
        amount: TOTAL_MULTIPLIER * workingGrid.n,
        detail: "All 100 cells struck! Grid completed.",
        gridId: gridDoc.id,
        createdAt: FieldValue.serverTimestamp(),
      });
    }

    return { status: "STRUCK" as const, cell, completed, miss, userData };
  });

  if (result.status === "REJECTED" && result.miss.shouldNotify && result.miss.missedDate) {
    const userSnap = await userRef.get();
    await sendMissAlerts(
      uid,
      userSnap.data() || {},
      result.miss.missedDate,
      result.miss.cellsLost,
      result.miss.amountLost,
      result.n
    );
  }
  return result;
});

export const deleteAccount = onCall({ region: REGION, enforceAppCheck: true }, async (request) => {
  if (!request.auth) throw new HttpsError("unauthenticated", "Sign in required.");
  const uid = request.auth.uid;
  const userRef = db().collection("users").doc(uid);

  const grids = await userRef.collection("grids").get();
  const events = await userRef.collection("events").get();
  const batch = db().batch();
  grids.forEach((doc) => batch.delete(doc.ref));
  events.forEach((doc) => batch.delete(doc.ref));
  batch.delete(userRef);
  await batch.commit();

  await admin.auth().deleteUser(uid);
  return { deleted: true };
});

export const checkMissedDays = onSchedule(
  {
    region: REGION,
    schedule: "0 0 * * *",
    timeZone: "Asia/Kolkata",
  },
  async () => {
    const todayIst = todayIstDate();
    const activeGrids = await db().collectionGroup("grids").where("status", "==", "ACTIVE").get();

    for (const gridDoc of activeGrids.docs) {
      const userRef = gridDoc.ref.parent.parent;
      if (!userRef) continue;
      const uid = userRef.id;

      const notificationPayload = await db().runTransaction(async (tx) => {
        const freshGrid = await tx.get(gridDoc.ref);
        const userSnap = await tx.get(userRef);
        const grid = freshGrid.data() as GridData | undefined;
        if (!grid) return null;

        const miss = evaluateMissedDay(grid, todayIst);
        if (!miss.wasReset) return null;

        tx.update(gridDoc.ref, {
          struck: miss.nextGrid.struck,
          lastStrikeDate: miss.nextGrid.lastStrikeDate ?? null,
          startDate: miss.nextGrid.startDate,
          awaitingRestart: miss.nextGrid.awaitingRestart,
          updatedAt: FieldValue.serverTimestamp(),
        });

        if (miss.shouldNotify && miss.missedDate) {
          tx.set(userRef.collection("events").doc(), {
            type: "MISS",
            amount: miss.amountLost,
            detail: `Missed ${miss.missedDate}: ${miss.cellsLost} cells cleared.`,
            gridId: gridDoc.id,
            createdAt: FieldValue.serverTimestamp(),
          });
          return {
            userData: userSnap.data() || {},
            missedDate: miss.missedDate,
            cellsLost: miss.cellsLost,
            amountLost: miss.amountLost,
            n: grid.n,
          };
        }
        return null;
      });

      if (notificationPayload) {
        await sendMissAlerts(
          uid,
          notificationPayload.userData,
          notificationPayload.missedDate,
          notificationPayload.cellsLost,
          notificationPayload.amountLost,
          notificationPayload.n
        );
      }
    }
  }
);
