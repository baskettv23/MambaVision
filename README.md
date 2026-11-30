# MambaVision

App Android de **películas y series** con estilo de Kronos Play: horizontal, oscura con dorado, destacado arriba, Top 10, Películas, Series, Buscar y Perfil.

## Cómo funciona
- **Catálogo:** TMDB (pósters, ratings, sinopsis, reparto, tráilers, temporadas y episodios). Pega tu API key gratis de [themoviedb.org](https://www.themoviedb.org/settings/api) en **Perfil**.
- **Video:** el botón *Ver ahora* busca la película o el episodio en **tu** proveedor: cuenta **Xtream Codes** (servidor, usuario, contraseña) o una **lista M3U** de VOD. Si hay varias versiones, te deja escoger (o usa la *Calidad preferida*).
- Seguir viendo con progreso, Mi lista, historial, ID de dispositivo y actualizaciones OTA desde Releases.

## Descargar
Cada push a `main` compila la APK en GitHub Actions y la publica en **Releases**.

## Panel de códigos (tokens)
La carpeta `docs/` tiene el panel web para vender acceso con códigos: clientes, demos, créditos y vendedores.
1. Crea un proyecto gratis en [supabase.com](https://supabase.com).
2. **SQL Editor** → pega todo `docs/supabase.sql` → **Run**.
3. **Authentication → Sign In / Providers → Email**: apaga **Confirm email**.
4. **Project Settings → API**: copia la *Project URL* y la *anon public key* y pégalas en:
   - `docs/index.html` (arriba: `SUPABASE_URL` y `SUPABASE_KEY`)
   - `app/src/main/java/com/baskettv23/mambavision/core/License.kt` (las mismas dos líneas)
5. **Settings → Pages** del repo: *Deploy from a branch* → `main` → `/docs`. El panel queda en `https://baskettv23.github.io/mambavision/`.
6. Entra al panel y toca **Crear cuenta**: la primera cuenta es la de admin.

Mientras `License.kt` tenga las llaves vacías, la app abre sin pedir código.
