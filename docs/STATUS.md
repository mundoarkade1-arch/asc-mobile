# Status

Última atualização: 13/11/2026. Conversão de híbrido (Capacitor) para nativo só celular com Glass UI.
**Ainda não compilado nem testado**: rodar o Actions e testar num celular. (07/12/2026: foco de áudio no player, "tentar de novo" nas telas e azul com mais contraste; ver CHANGELOG.)

## Carregamento (27/12/2026)
- Xtream: listas e categorias em arquivo (`SearchIndex.page`/`categories`), 6 h; `warm` prepara em segundo plano.
- M3U: cópia compactada na memória (`M3uApi.cache`) e em arquivo criptografado (`M3uDisk`).
- Tela de carregamento: `Loading` (marca "lista + dia"), chamada por `HomeActivity.openContent`.

## Tela por tela
- Home: cabeçalho (ícone, busca, atualizar), destaque (1º filme), Continue assistindo, Ao vivo agora,
  Filmes e Séries em alta, "Ver todos". Navegação inferior em cápsula de vidro (`layout_nav.xml`).
- Canais / Filmes / Séries (`BrowseActivity`, `M3uBrowseActivity`): chips de categoria
  (`CategoryChips`, adultos por último com cadeado/PIN). Canais = cards (`item_channel.xml`,
  `ChannelRow`) com selo HD/FHD/SD, AGORA com barra, A SEGUIR; 24h = barra esmaecida.
  Filmes/séries = grade de 3 colunas.
- Busca: `SearchActivity.open` (Home e abas) procura canais, filmes e séries juntos; regras em `SearchMatch`.
- Player (`MainActivity`): paisagem, ⋮ Opções, deslizar troca canal.

## Decisões
- Vidro feito com formas translúcidas + borda (sem blur real): leve em listas.
- Sem "+ Minha lista" (favoritos não existem no app).
- Sem ícone/fundo de marca enviados: ícone e fundo são vetores/gradientes (trocáveis em
  `ic_launcher_fg.xml`, `ic_launcher_bg.xml`, `bg_gradient.xml`).
- XtreamApi, M3uApi e a busca ganharam mudanças em 12/2026 (ver CHANGELOG).
