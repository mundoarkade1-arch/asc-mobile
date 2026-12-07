# Testes de segurança

## Executados neste ambiente
| Teste | Resultado |
|---|---|
| Leitura de todo o manifest, build, workflows e dos arquivos de rede/armazenamento | Feito |
| Busca por segredos (api key, token, senha, chaves privadas, .jks, .env) | Nada encontrado no código |
| Busca por logs, WebView, componentes exportados, intents inseguros | Nada encontrado |
| Análise de sintaxe Java dos 6 arquivos alterados (javalang) | Aprovada |
| Validação dos arquivos YAML alterados | Aprovada |

## Executados em 07/12/2026 (alterações desta versão)
| Teste | Resultado |
|---|---|
| Criptografar e descriptografar o `chaves.txt` com o mesmo comando do `criar-chave.yml` (openssl AES-256, pbkdf2) | Ida e volta idênticas; senha errada falha; texto aberto apagado |
| Validação dos YAML (`criar-chave.yml`, `dependabot.yml`, `apk.yml`) | Aprovada |
| Checagem de sintaxe Java dos arquivos alterados (javac, sem Android SDK) | Sem erro de sintaxe (erros de símbolo do Android são esperados sem o SDK) |
| Contraste do novo azul com texto branco (cálculo WCAG) | 4,92:1 (botão), 6,62:1 (pressionado) |

## NÃO VERIFICADO (precisa do seu celular / do GitHub Actions)
- Som do player: ligar durante um filme/canal e ver se pausa e volta; desconectar o fone e ver se pausa. Conferir que o canal ao vivo NÃO reabre sozinho depois de uma ligação.
- "Tentar de novo": ligar o modo avião, abrir Canais/Filmes/Séries/Busca, ver o aviso, desligar o modo avião e tocar na mensagem.
- Azul novo: ver botão Entrar, chips, menu de baixo e selo HD/FHD no celular.
- Fluxo `Criar chave` com e sem o segredo `EXPORT_PASS`, e abrir o `chaves.enc` com o comando do resumo.
- Compilação do app (sem Android SDK aqui). Rodar o workflow **Gerar APK** e confirmar que fica verde.
- Login Xtream e M3U, com e sem https; redirecionamento https→http deve falhar com erro de conexão.
- Reabrir o app mantém o login; "Continue assistindo" continua funcionando.
- Fluxo `Criar chave` com e sem o segredo `EXPORT_PASS` (sem ele deve falhar com mensagem clara).

Ferramentas como Semgrep, CodeQL, Gitleaks, Trivy e OWASP ZAP **não foram executadas**.
