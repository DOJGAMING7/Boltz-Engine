export default {
  async fetch(request) {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return Response.json({
        ok: true,
        service: "boltz-engine-worker",
        ts: Date.now()
      });
    }

    if (request.method === "POST" && url.pathname === "/state") {
      let body;
      try {
        body = await request.json();
      } catch {
        return Response.json({ ok: false, error: "invalid_json" }, { status: 400 });
      }

      const pkg = body?.app?.packageName ?? null;
      const pid = body?.process?.pid ?? null;
      const mapsCount = Array.isArray(body?.maps) ? body.maps.length : 0;
      const memCount = Array.isArray(body?.memory) ? body.memory.length : 0;

      return Response.json({
        ok: true,
        received: true,
        note: "state received",
        ts: Date.now(),
        summary: {
          packageName: pkg,
          pid,
          mapsCount,
          memCount
        }
      });
    }

    return Response.json({
      ok: false,
      error: "not_found",
      path: url.pathname
    }, { status: 404 });
  }
};
