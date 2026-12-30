{
  // Galeria: setas na tela (as setas do teclado já rolam a área focada)
  const g = document.getElementById('galeria');
  if (g) {
    const suave = matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth';
    const anda = d => g.scrollBy({ left: d * (g.firstElementChild.offsetWidth + 24), behavior: suave });
    document.getElementById('volta').addEventListener('click', () => anda(-1));
    document.getElementById('vai').addEventListener('click', () => anda(1));
  }

  // Links da última versão publicada nos Releases. Se a consulta falhar,
  // valem os links que já estão escritos na página.
  const repo = 'MatheusTGP/BrasilLauncher-Android';
  const base = `https://github.com/${repo}/releases/download/`;
  const abis = ['arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86'];
  fetch(`https://api.github.com/repos/${repo}/releases/latest`)
    .then(r => r.ok ? r.json() : Promise.reject(r.status))
    .then(rel => {
      // Página de novidades: avisa se saiu uma versão que ainda não está nela
      const aviso = document.getElementById('mais-nova');
      if (aviso && !document.querySelector(`[data-tag="${CSS.escape(rel.tag_name)}"]`)) {
        const a = document.createElement('a');
        a.href = `https://github.com/${repo}/releases/latest`;
        a.textContent = `Saiu a ${rel.tag_name}: veja no GitHub`;
        aviso.append(a);
        aviso.hidden = false;
      }
      const apks = {};
      for (const a of rel.assets) {
        if (!a.name.endsWith('.apk') || !a.browser_download_url.startsWith(base)) continue;
        apks[abis.find(x => a.name.endsWith(`-${x}.apk`)) || 'universal'] = a;
      }
      // Só troca se a versão tiver todos os arquivos, para não misturar versões
      if (![...abis, 'universal'].every(x => apks[x])) return;
      for (const e of document.querySelectorAll('[data-versao]')) e.textContent = rel.tag_name.replace(/^v/, '');
      for (const e of document.querySelectorAll('[data-apk]')) e.href = apks[e.dataset.apk].browser_download_url;
      for (const e of document.querySelectorAll('[data-tamanho]')) e.textContent = Math.round(apks[e.dataset.tamanho].size / 1e6) + ' MB';
    })
    .catch(() => {});
}
