# Changelog

## Carregamento igual ao da TV (27/12/2026)
**Ainda não testado num celular: rode o "Gerar APK" e teste.**
- Canais, filmes, séries e categorias aparecem na hora, pelo que já está guardado no celular (renovado depois de 6 horas). Sem internet, mostra o guardado.
- Com a página inicial pronta, o app prepara a busca dos três tipos em segundo plano. Ao abrir o vídeo, o preparo para.
- Tela de carregamento como na TV, com o passo ("1 de 3"): na primeira abertura do dia, ao adicionar ou trocar de lista e no "Atualizar".
- Lista M3U: fica guardada no celular, criptografada (o endereço dentro dela tem a senha).
- Busca separada em três partes: Canais ao vivo, Filmes e Séries.
- Teste novo: lista guardada (`tests/cache`, roda junto em `sh tests/check.sh`).

## Busca única e visual padronizado (26/12/2026)
**Ainda não testado num celular: rode o "Gerar APK" e teste.**
- Busca: um toque abre o teclado e procura canais, filmes e séries juntos, cada um com o selo "Ao vivo", "Filme" ou "Série". Melhores resultados primeiro; entende nome sem hífen e um erro de digitação. Dá para refazer a busca na própria tela.
- Busca mais rápida: os três tipos em paralelo; o índice guarda o nome já preparado; índice antigo responde na hora e é refeito depois. Na lista M3U, uma leitura só.
- Controle parental: a busca no servidor agora também esconde o que está em categoria adulta.
- Visual: um só conjunto de cores (`asc_colors.xml` e `Ui.java`), cantos e estilos (`styles.xml`) em telas e janelas. Saiu a saudação da página inicial.
- Teste novo: `sh tests/check.sh`.

## Chave protegida, som do player e interface (07/12/2026)
**Ainda não compilado nem testado: rode o "Gerar APK" e teste no celular (ver docs/SECURITY_TESTS.md).**
- Corrigido (segurança): o fluxo `criar-chave.yml` do repositório ainda gravava a chave e as senhas em texto aberto. Agora o arquivo sai criptografado (`chaves.enc`) e o fluxo **falha se faltar o segredo `EXPORT_PASS`**. Crie esse segredo antes de rodar o fluxo.
- Novo: `.gitignore` e `.github/dependabot.yml` (a versão anterior do ZIP não os trazia; arquivos com ponto costumam ficar de fora do upload).
- Novo (player): o vídeo pausa sozinho numa ligação, quando outro app toca som e quando o fone é desconectado (foco de áudio). Não muda as regras de buffer, tentativas nem troca de canal.
- Mudou (interface): o azul dos botões, chips selecionados, menu e selo HD/FHD ficou um pouco mais escuro (`asc_blue_strong`) para o texto branco ficar legível (contraste 4,9:1; antes 3,8:1). O botão pressionado ficou mais escuro em vez de mais claro (antes 2,4:1).
- Mudou (interface): o item da lista de categorias ficou com 48dp de altura (antes 44dp), o mínimo recomendado para toque.
- Novo (interface): quando uma tela não consegue carregar (Canais, Filmes, Séries, episódios, busca e a página inicial), a mensagem de erro agora diz "Toque aqui para tentar de novo" e o toque recarrega.

## Várias listas e janela de atualização (06/12/2026)
- Novo: janela de atualização no meio da tela, com o fundo escurecido (e desfocado nos Androids que permitem). Dois botões: "Atualizar agora" e "Depois". Não força nada: "Depois" (ou voltar) fecha e o app segue normal; a janela só volta na próxima vez que o app for aberto. Ao atualizar, mostra a barra de andamento e, se falhar, "Tentar de novo". Aparece na página inicial e na tela de login; "Verificar atualização" em Ajustes também usa a janela.
- Novo: várias listas (até 10). Em Ajustes > Minhas listas: ver as listas salvas (a que está em uso leva uma bolinha), trocar de lista, remover e "+ Adicionar lista". Na tela de login há o campo "Nome da lista (opcional)"; sem nome, o app usa o endereço do servidor.
- Novo: cada lista tem o seu "Continue assistindo". Quem já tinha login salvo ganha a primeira lista automaticamente, sem perder o "Continue assistindo".
- Segurança: as listas ficam guardadas criptografadas (mesma chave do Android Keystore do login). Se o Keystore não funcionar, ficam só na memória, nunca em texto aberto.

## Canais ao vivo: bolinha, retomada e canais 24h (06/12/2026)
- Novo: no lugar do texto "Carregando..." no alto, agora aparece só uma bolinha girando, flutuando no meio da tela.
- Novo: se o canal ao vivo travar, cair ou o servidor fechar a conexão, o app reabre sozinho, do zero (até 3 vezes; na 2ª troca o formato .ts/.m3u8). Se ainda assim não responder, aparece "Canal indisponível no momento" no meio da tela, acima do botão de pausa, e o app continua tentando a cada 15 segundos. Quando o canal voltar, a mensagem some sozinha.
- Novo: canais 24 horas (nome com "24h", "24 horas", "24/7") e canais adultos usam um ajuste mais paciente: mais reserva de vídeo (começa com 2 s e, depois de travar, junta 10 s), mais tempo de espera do servidor (eles demoram para iniciar) e sem aceleração para alcançar o "ao vivo".
- Novo: se o endereço diz ".m3u8" mas o servidor manda vídeo direto (.ts), o app tenta como vídeo direto antes de desistir.
- Mudou: no canal ao vivo, qualquer erro agora é tentado de novo (até 4 vezes) antes de avisar. Erros que repetir não resolve (endereço recusado 401/403/404, vídeo que o aparelho não decodifica) avisam logo.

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
