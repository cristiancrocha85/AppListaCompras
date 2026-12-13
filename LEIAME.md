# App Lista de Compras (Android)

App de lista de compras para o celular. É o que os usuários instalam (por APK, pelas Releases deste repositório).

- **Entrar:** a pessoa só digita o nome. Não precisa de cadastro nem de e-mail. Se quiser, liga uma conta Google
  depois, para não perder as listas ao trocar de celular.
- **Listas:** cada um cria as suas. Para compartilhar, manda o **link** da lista (para uma pessoa ou para um grupo
  do WhatsApp). Quem toca no link entra na lista e vê tudo na hora.
- **No mercado:** itens agrupados por categoria, um toque marca, o que foi comprado desce para "No carrinho",
  e a tela fica acesa. O valor já vem com o **último preço que a própria pessoa pagou**.
- **Comprou tudo:** a lista fecha sozinha. **Não comprou tudo:** "Encerrar compra" fecha como **compra parcial**
  (o que não foi comprado fica com R$ 0,00) e oferece "Nova com o que faltou".
- **Comprar de novo:** cria uma cópia zerada; a lista antiga continua com os valores da compra.
- **Fora do catálogo:** o produto entra só naquela lista e o nome vai como sugestão para o administrador.
- **Catálogo:** mantido pelo software do administrador (outro repositório, privado). O app só lê.

## Estrutura
- `app/`: código do app (Kotlin + Jetpack Compose + Firebase).
  - `Nuvem.kt`: tudo o que lê e grava no Firebase. `ContaGoogle.kt`: ligar/entrar com a conta Google.
  - `MainActivity.kt` e `Telas.kt`: as telas.
- `app/src/main/res/drawable/ic_p_*.xml`: figuras dos produtos e das categorias.
- `app/src/beta/`: o que muda no app de TESTE (ícone e barra laranja, nome "Lista TESTE"). O Android não aceita
  variante com nome começando com "test", por isso a pasta se chama `beta`.
- `firebase/firestore.rules`: regras de segurança do banco (quem pode ver e mexer em quê).
- `docs/`: páginas do GitHub Pages: convite (o link das listas), privacidade e página de download.
- `.github/workflows/android.yml`: gera o `.apk` e publica a Release quando você cria uma tag.

## Oficial e Teste
| | Oficial | Teste |
|---|---|---|
| App | verde, "Lista de Compras" (`br.listacompras.app`) | laranja, "Lista TESTE" (`br.listacompras.app.teste`) |
| Firebase | projeto oficial | projeto de teste |
| Tag | `android-v1.0.0` | `android-teste-v1.0.0` (pré-lançamento) |

Os dois apps podem ficar instalados juntos no mesmo celular.

---

## Configurar (uma vez)

### 1. Chave de assinatura do Android
O Android só instala uma atualização por cima se o APK novo for assinado com a **mesma chave** do anterior.
1. No PC, com o Java instalado (o Android Studio já traz o `keytool`):
   ```
   keytool -genkey -v -keystore listacompras.jks -keyalg RSA -keysize 2048 -validity 10000 -alias listacompras
   ```
2. Anote o **SHA-1** da chave (vai ser pedido no Firebase):
   ```
   keytool -list -v -keystore listacompras.jks -alias listacompras
   ```
3. **Guarde o `listacompras.jks` e as senhas num lugar seguro, fora do repositório.**

### 2. Dois projetos no Firebase (faça tudo duas vezes: oficial e teste)
Em https://console.firebase.google.com :
1. **Adicionar projeto**: por exemplo `lista-compras` (oficial) e `lista-compras-teste`. O Google Analytics não é necessário.
2. **Authentication › Começar › Método de login**: ative **Anônimo** e **Google**.
3. **Firestore Database › Criar banco de dados**: local `southamerica-east1 (São Paulo)`, modo **produção**.
   Depois, na aba **Regras**, apague o que estiver lá, cole o conteúdo de `firebase/firestore.rules` e clique em **Publicar**.
4. **Configurações do projeto (engrenagem) › Seus apps › Android**:
   - pacote `br.listacompras.app` no oficial, `br.listacompras.app.teste` no teste;
   - em **Impressão digital SHA-1**, cole o SHA-1 do passo 1.2 (sem ele, o login com a conta Google não funciona);
   - baixe o **`google-services.json`**.
5. **Configurações do projeto › Contas de serviço › Gerar nova chave privada**: esse arquivo é para o software do
   administrador (PC). Guarde fora do GitHub.

### 3. Secrets do GitHub
Neste repositório: **Settings › Secrets and variables › Actions › New repository secret**:
| Nome | Conteúdo |
|---|---|
| `GOOGLE_SERVICES_OFICIAL` | o conteúdo inteiro do `google-services.json` do projeto oficial |
| `GOOGLE_SERVICES_TESTE` | o conteúdo inteiro do `google-services.json` do projeto de teste |
| `KEYSTORE_BASE64` | a chave em texto: no PowerShell, `[Convert]::ToBase64String([IO.File]::ReadAllBytes("listacompras.jks")) \| Set-Clipboard` |
| `KEYSTORE_PASSWORD` | a senha do keystore |
| `KEY_ALIAS` | `listacompras` |
| `KEY_PASSWORD` | a senha da chave (normalmente a mesma) |

Os `google-services.json` não vão para o repositório (estão no `.gitignore`).

### 4. Páginas (convite e privacidade)
**Settings › Pages › Build and deployment**: Source **Deploy from a branch**, branch **main**, pasta **/docs**, Save.
Em alguns minutos o link das listas passa a funcionar: `https://cristiancrocha85.github.io/AppListaCompras/convite.html`.

## Publicar uma versão
Primeiro o teste:
```
git tag android-teste-v1.0.0
git push origin android-teste-v1.0.0
```
Testou no app laranja? Então o oficial:
```
git tag android-v1.0.0
git push origin android-v1.0.0
```
A aba **Actions** mostra a compilação, e a **Releases** recebe o `.apk`. O app instalado oferece a atualização sozinho.

Também dá para compilar sem tag em **Actions › App Android › Run workflow** (fica para baixar na própria execução).
Sem os Secrets, essa execução só confere se o código compila: o APK gerado não conecta no Firebase.

## Instalar no celular
Mande o link `https://github.com/cristiancrocha85/AppListaCompras/releases/latest` (ou a página
`https://cristiancrocha85.github.io/AppListaCompras/`). O Android pede para liberar a instalação de apps
dessa fonte na primeira vez.
