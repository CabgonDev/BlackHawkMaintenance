const crypto = require("crypto");
const { FieldValue } = require("firebase-admin/firestore");
const { verifiedCaller } = require("./adminUserHandlers");

const INSTALLATION_COLLECTION = "developer_notification_installations";
const RECEIPT_COLLECTION = "developer_notification_receipts";
const MAX_FID_LENGTH = 256;
const MIN_FID_LENGTH = 4;
const NOTIFICATION_ROLES = new Set(["admin", "developer"]);

function text(value, maxLength, fallback = "") {
  const result = typeof value === "string" ? value.trim() : "";
  if (!result || result.length > maxLength || /[\r\n]/.test(result)) return fallback;
  return result;
}

function fidDocumentId(fid) {
  return crypto.createHash("sha256").update(fid).digest("hex");
}

function receiptDocumentId(key) {
  return crypto.createHash("sha256").update(key).digest("hex");
}

function createDeveloperNotificationHandlers(admin, HttpsError, fieldValue = FieldValue) {
  const timestamp = () => fieldValue.serverTimestamp();

  function parsePayload(request) {
    const payload = request?.data;
    if (!payload || typeof payload !== "object" || Array.isArray(payload)) {
      throw new HttpsError("invalid-argument", "Payload inválido.");
    }
    return payload;
  }

  function parseInstallation(request) {
    const payload = parsePayload(request);
    const fid = text(payload.fid, MAX_FID_LENGTH);
    const platform = text(payload.platform, 20).toLowerCase();
    if (fid.length < MIN_FID_LENGTH || platform !== "android") {
      throw new HttpsError("invalid-argument", "Identificador de instalación inválido.");
    }
    return { fid, platform };
  }

  async function requireNotificationRecipient(verifiedUid) {
    const user = await admin.firestore().collection("users").doc(verifiedUid).get();
    const role = String(user.get("role") || "").trim().toLowerCase();
    const status = String(user.get("status") || "").trim().toLowerCase();
    if (!user.exists || user.get("uid") !== verifiedUid || !NOTIFICATION_ROLES.has(role) ||
        status !== "approved" || user.get("authSyncPending") === true ||
        user.get("deletionPending") === true) {
      throw new HttpsError(
        "permission-denied",
        "Solo un administrador o developer aprobado puede recibir alertas."
      );
    }
  }

  async function isEligibleNotificationRecipient(uid) {
    const normalizedUid = text(uid, 128);
    if (!normalizedUid) return false;
    const user = await admin.firestore().collection("users").doc(normalizedUid).get();
    const role = String(user.get("role") || "").trim().toLowerCase();
    const status = String(user.get("status") || "").trim().toLowerCase();
    return user.exists && user.get("uid") === normalizedUid && NOTIFICATION_ROLES.has(role) &&
      status === "approved" && user.get("authSyncPending") !== true &&
      user.get("deletionPending") !== true;
  }

  async function registerInstallation(request) {
    const verified = await verifiedCaller(admin, HttpsError, request);
    const { fid, platform } = parseInstallation(request);
    await requireNotificationRecipient(verified.uid);

    const ref = admin.firestore().collection(INSTALLATION_COLLECTION).doc(fidDocumentId(fid));
    await ref.set({
      uid: verified.uid,
      fid,
      identifierType: "fid",
      platform,
      active: true,
      updatedAt: timestamp(),
    }, { merge: true });
    return { ok: true };
  }

  async function unregisterInstallation(request) {
    const verified = await verifiedCaller(admin, HttpsError, request);
    const { fid } = parseInstallation(request);
    await requireNotificationRecipient(verified.uid);

    await admin.firestore().collection(INSTALLATION_COLLECTION)
      .doc(fidDocumentId(fid))
      .delete();
    return { ok: true };
  }

  async function claimReceipt(key, kind) {
    const ref = admin.firestore().collection(RECEIPT_COLLECTION).doc(receiptDocumentId(key));
    const claimed = await admin.firestore().runTransaction(async tx => {
      const current = await tx.get(ref);
      if (current.exists) return false;
      tx.create(ref, { kind, createdAt: timestamp() });
      return true;
    });
    return { ref, claimed };
  }

  function shouldRemoveFid(error) {
    return error === "messaging/installation-id-not-registered" ||
      error === "messaging/invalid-recipient";
  }

  async function sendBatch(messaging, docs, message) {
    let sent = 0;
    for (let start = 0; start < docs.length; start += 500) {
      const batch = docs.slice(start, start + 500);
      const response = await messaging.sendEachForMulticast({
        fids: batch.map(doc => doc.get("fid")),
        notification: { title: message.title, body: message.body },
        data: message.data,
      });
      sent += response.successCount;
      await Promise.all(response.responses.map((result, index) => {
        const code = result.error?.code;
        if (result.success || !shouldRemoveFid(code)) return undefined;
        return batch[index].ref.delete();
      }));
    }
    return sent;
  }

  async function sendToNotificationRecipients(key, message) {
    const { ref, claimed } = await claimReceipt(key, message.data.kind);
    if (!claimed) return { sent: 0, duplicate: true };

    try {
      const firestore = admin.firestore();
      const fidSnapshot = await firestore.collection(INSTALLATION_COLLECTION).get();
      const recipientUids = new Set(
        fidSnapshot.docs.map(doc => text(doc.get("uid"), 128)).filter(Boolean)
      );
      const eligibleUids = new Set(
        (await Promise.all([...recipientUids].map(async uid =>
          (await isEligibleNotificationRecipient(uid)) ? uid : null
        ))).filter(Boolean)
      );
      const fidDocs = fidSnapshot.docs.filter(doc =>
        eligibleUids.has(text(doc.get("uid"), 128)) &&
        doc.get("active") !== false &&
        text(doc.get("fid"), MAX_FID_LENGTH).length >= MIN_FID_LENGTH
      );
      const messaging = admin.messaging();
      const sent = await sendBatch(messaging, fidDocs, message);
      return { sent, duplicate: false };
    } catch (error) {
      await ref.delete().catch(() => undefined);
      throw error;
    }
  }

  function userLabel(data, uid) {
    return text(data.email, 160) || text(data.nombre, 120) || `UID ${uid.slice(0, 8)}`;
  }

  async function notifyNewUser(event) {
    const snapshot = event?.data;
    if (!snapshot?.exists) return null;
    const data = snapshot.data() || {};
    if (String(data.status || "").trim().toLowerCase() !== "pending") return null;
    const uid = text(snapshot.id, 128, "unknown");
    return sendToNotificationRecipients(`new-user:${uid}`, {
      title: "Nueva solicitud de acceso",
      body: `Pendiente: ${userLabel(data, uid)}`,
      data: { kind: "new_user", uid },
    });
  }

  async function notifyDeviceReset(event) {
    const before = event?.data?.before?.data?.() || {};
    const afterSnapshot = event?.data?.after;
    if (!afterSnapshot?.exists) return null;
    const after = afterSnapshot.data() || {};
    const reset = after.deviceBindingReset;
    const previousReset = before.deviceBindingReset;
    if (!reset || String(reset.status || "").trim().toLowerCase() !== "pending" ||
        String(previousReset?.status || "").trim().toLowerCase() === "pending") return null;

    const uid = text(event.params?.uid || afterSnapshot.id, 128, "unknown");
    const requestId = text(reset.requestId, 128, "unknown");
    return sendToNotificationRecipients(`device-reset:${uid}:${requestId}`, {
      title: "Solicitud de restablecimiento",
      body: `Pendiente: ${userLabel(after, uid)} · Folio ${requestId.slice(0, 12)}`,
      data: {
        kind: "device_reset",
        uid,
        requestId,
        diagnosticId: text(reset.diagnosticId, 64, ""),
      },
    });
  }

  return {
    notifyDeviceReset,
    notifyNewUser,
    registerInstallation,
    unregisterInstallation,
  };
}

module.exports = {
  createDeveloperNotificationHandlers,
  fidDocumentId,
  receiptDocumentId,
};
