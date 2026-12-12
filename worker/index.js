// Uygulamanın okuduğu ayarları wrangler.toml içindeki [vars.app] bölümünden verir.
export default {
  async fetch(request, env) {
    const a = env.app || {};
    const body = JSON.stringify({
      systemPrompt: a.system_prompt || "",
      model: a.model || "",
      announcement: a.announcement || "",
      chips: Array.isArray(a.chips) ? a.chips : [],
    });
    return new Response(body, {
      headers: {
        "content-type": "application/json; charset=utf-8",
        "access-control-allow-origin": "*",
        "cache-control": "no-store",
      },
    });
  },
};
