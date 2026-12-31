# MeuDeck para Android

Cada mudança enviada para a branch `main` gera um APK novo em **Releases** (veja `.github/workflows/apk.yml`).
Precisa do segredo `CHAVE` em Settings > Secrets and variables > Actions. Nunca envie o arquivo da chave para cá.

- `app/src/main/assets/index.html`: a barra, os menus e os ícones
- `app/src/main/java/br/ramos/meudeck/MainActivity.java`: as telas dos jogos
- `app/src/main/java/br/ramos/meudeck/Ligado.java`: o segundo plano
