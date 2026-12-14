const functions = require("firebase-functions");
const admin = require("firebase-admin");

admin.initializeApp();

exports.sendMomoPushNotification = functions.database
  .ref("/momo_chat/messages/{receiverCode}/{messageId}")
  .onCreate(async (snapshot, context) => {
    const receiverCode = context.params.receiverCode;
    const messageId = context.params.messageId;
    const data = snapshot.val();

    if (!data) return null;

    try {
      const tokenSnapshot = await admin
        .database()
        .ref(`/momo_chat/fcm_tokens/${receiverCode}`)
        .once("value");

      const fcmToken = tokenSnapshot.val();

      if (!fcmToken || typeof fcmToken !== "string") {
        console.log(`No valid FCM token registered for receiver ${receiverCode}`);
        return null;
      }

      const payload = {
        token: fcmToken,
        data: {
          id: String(data.id || messageId),
          send: String(data.send || ""),
          text: String(data.text || ""),
          time: String(data.time || Date.now()),
          mType: String(data.mType || "0"),
          fId: String(data.fId || ""),
          cKey: String(data.cKey || ""),
          cIv: String(data.cIv || ""),
          fSize: String(data.fSize || "0"),
          bPrev: String(data.bPrev || ""),
          rId: String(data.rId || ""),
          rText: String(data.rText || ""),
          rSend: String(data.rSend || "")
        },
        android: {
          priority: "high"
        }
      };

      const response = await admin.messaging().send(payload);
      console.log("FCM notification dispatched successfully:", response);
      return response;
    } catch (error) {
      console.error("Error sending FCM notification:", error);
      return null;
    }
  });

exports.sendMomoCallNotification = functions.database
  .ref("/calls/current_call/status")
  .onWrite(async (change, context) => {
    const newStatus = change.after.val();
    if (!newStatus || (newStatus !== "calling" && newStatus !== "ended")) {
      return null;
    }

    try {
      const parentSnap = await change.after.ref.parent.once("value");
      const callData = parentSnap.val();
      if (!callData || !callData.receiver) return null;

      const receiverId = String(callData.receiver).trim().toLowerCase();
      const receiverCode = receiverId === "kanu" ? "1" : receiverId === "momo" ? "2" : "";
      if (!receiverCode) return null;

      if (newStatus === "calling") {
        const callTs = Number(callData.timestamp || 0);
        if (callTs > 0 && Date.now() - callTs > 60000) {
          console.log("Skipping stale call FCM trigger");
          return null;
        }
      }

      const tokenSnapshot = await admin
        .database()
        .ref(`/momo_chat/fcm_tokens/${receiverCode}`)
        .once("value");

      const fcmToken = tokenSnapshot.val();
      if (!fcmToken || typeof fcmToken !== "string") {
        console.log(`No valid FCM token registered for call receiver ${receiverCode}`);
        return null;
      }

      const dataPayload =
        newStatus === "calling"
          ? {
              type: "incoming_call",
              caller: String(callData.caller || ""),
              receiver: String(callData.receiver || ""),
              channelName: String(callData.channelName || "momo_private_voice_room"),
              callType: String(callData.callType || "audio"),
              timestamp: String(callData.timestamp || Date.now())
            }
          : {
              type: "call_ended",
              caller: String(callData.caller || ""),
              receiver: String(callData.receiver || ""),
              timestamp: String(Date.now())
            };

      const payload = {
        token: fcmToken,
        data: dataPayload,
        android: {
          priority: "high"
        }
      };

      const response = await admin.messaging().send(payload);
      console.log(`FCM call (${newStatus}) dispatched successfully:`, response);
      return response;
    } catch (error) {
      console.error("Error sending FCM call notification:", error);
      return null;
    }
  });

exports.sendMomoVibrateNudge = functions.database
  .ref("/calls/vibrate_nudge")
  .onWrite(async (change, context) => {
    const nudgeData = change.after.val();
    if (!nudgeData || !nudgeData.receiver) return null;

    try {
      const nudgeTs = Number(nudgeData.timestamp || 0);
      if (nudgeTs > 0 && Date.now() - nudgeTs > 30000) {
        console.log("Skipping stale vibrate nudge trigger");
        return null;
      }

      const receiverId = String(nudgeData.receiver).trim().toLowerCase();
      const receiverCode = receiverId === "kanu" ? "1" : receiverId === "momo" ? "2" : "";
      if (!receiverCode) return null;

      const tokenSnapshot = await admin
        .database()
        .ref(`/momo_chat/fcm_tokens/${receiverCode}`)
        .once("value");

      const fcmToken = tokenSnapshot.val();
      if (!fcmToken || typeof fcmToken !== "string") {
        console.log(`No valid FCM token registered for vibrate receiver ${receiverCode}`);
        return null;
      }

      const payload = {
        token: fcmToken,
        data: {
          type: "vibrate_nudge",
          sender: String(nudgeData.sender || ""),
          receiver: receiverId,
          timestamp: String(nudgeTs || Date.now())
        },
        android: {
          priority: "high",
          ttl: 30000
        }
      };

      const response = await admin.messaging().send(payload);
      console.log("FCM stealth vibrate nudge dispatched successfully:", response);
      return response;
    } catch (error) {
      console.error("Error sending FCM vibrate nudge:", error);
      return null;
    }
  });
