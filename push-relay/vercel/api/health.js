export default function handler(req, res) {
  if (req.method !== "GET") {
    res.status(405).end("Method Not Allowed");
    return;
  }
  const configured = Boolean(
    process.env.FIREBASE_PROJECT_ID &&
      process.env.FIREBASE_CLIENT_EMAIL &&
      process.env.FIREBASE_PRIVATE_KEY
  );
  res.status(200).json({ ok: true, stateless: true, e2ee: true, configured });
}
