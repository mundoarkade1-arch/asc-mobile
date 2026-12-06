# Changelog

## HTTP no IPTV (06/12/2026)
- Corrigido: login, lista M3U e dados do servidor não aceitavam quando um endereço https mandava para um servidor http (comum em links curtos de lista). Agora aceitam, como o player já fazia. http continua liberado em todo o app.

## Categorias por botão (29/11/2026)
- Novo: em Canais, Filmes e Séries (servidor e lista M3U) a faixa de categorias foi trocada por um botão "Categoria: ...". Ao tocar, abre uma janela de baixo para cima com todas as categorias; escolher uma troca a lista. Com muitas categorias, aparece um campo para buscar. O cadeado e a senha do controle parental continuam funcionando.

## Player: imagem encaixada e botões (29/11/2026)
- Novo: o player agora abre com a imagem ENCAIXADA (inteira, com o placar; podem sobrar barras pretas). Botão no canto de cima, à direita, alterna entre encaixada e expandida; a escolha fica guardada até apertar de novo.
- Novo: botão de voltar redondo, de vidro, com seta fina (sai do player e volta para a grade).

## Controle parental (24/11/2026)
- Corrigido: a lista de nomes adultos era curta e não pegava "OnlyFans" nem "Privacy". Agora é uma lista única e ampla (categoria, canal, filme e série), sem diferença entre categoria e nome. Também pega "sexo", "erótico", "nude", "fetiche", "18+", etc., sem bloquear "sexta".

## Auditoria de segurança (24/11/2026)
- Corrigido: fluxo `criar-chave.yml` publicava a chave de assinatura e as senhas em texto aberto num artifact; agora sai criptografado e exige o segredo `EXPORT_PASS`.
- Corrigido: redirecionamento de https para http não é mais seguido em `XtreamApi`, `M3uApi` e `LoginChecker` (a senha viaja na URL).
- Corrigido: `CredentialStore` e `ContinueStore` não gravam mais em texto aberto se o Keystore falhar.
- Novo: aviso na tela de login quando o endereço usa http.
- Novo: `.gitignore` (chaves, segredos e arquivos de build) e `.github/dependabot.yml` (atualização semanal de dependências e Actions).
- Novo: documentos `SECURITY.md`, `docs/SECURITY_AUDIT.md`, `docs/SECURITY_CHECKLIST.md`, `docs/SECURITY_TESTS.md`.
