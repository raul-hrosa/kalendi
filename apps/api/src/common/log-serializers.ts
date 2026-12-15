/** Mascara o que não pode ir para o log numa URL: o token dos convites e qualquer `?token=`. */
export function scrubUrl(url: string | undefined): string | undefined {
  if (!url) return url;
  return url
    .replace(/(\/invites\/)[^/?#]+/g, '$1[oculto]')
    .replace(/([?&]token=)[^&#]*/g, '$1[oculto]');
}

/** Só id, método e URL mascarada: sem cabeçalhos (cookie, autorização) nem corpo (senha, token). */
export function requestSerializer(req: { id?: unknown; method?: string; url?: string }) {
  return { id: req.id, method: req.method, url: scrubUrl(req.url) };
}
