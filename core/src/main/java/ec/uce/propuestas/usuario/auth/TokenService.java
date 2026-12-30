package ec.uce.propuestas.usuario.auth;

import ec.uce.propuestas.usuario.RefreshToken;
import ec.uce.propuestas.usuario.TipoToken;
import ec.uce.propuestas.usuario.TokenUsuario;
import ec.uce.propuestas.usuario.Usuario;
import io.smallrye.jwt.build.Jwt;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@ApplicationScoped
public class TokenService {

    @ConfigProperty(name = "app.auth.refresh-ttl-recordado")
    Duration refreshTtlRecordado;

    @ConfigProperty(name = "app.auth.refresh-ttl-sesion")
    Duration refreshTtlSesion;

    @ConfigProperty(name = "app.auth.verificacion-ttl")
    Duration verificacionTtl;

    @ConfigProperty(name = "app.auth.reset-ttl")
    Duration resetTtl;

    @ConfigProperty(name = "app.auth.invitacion-ttl")
    Duration invitacionTtl;

    @ConfigProperty(name = "smallrye.jwt.new-token.issuer")
    String issuer;

    private static final long ACCESS_TOKEN_TTL_SECONDS = 3600L;
    private static final SecureRandom RANDOM = new SecureRandom();

    // ---------- Access token (JWT) ----------

    public String mintAccessToken(Usuario usuario) {
        return Jwt.issuer(issuer)
                .upn(usuario.email)
                .groups(Set.of(usuario.rol.name()))
                .expiresIn(ACCESS_TOKEN_TTL_SECONDS)
                .sign();
    }

    // ---------- Refresh tokens ----------

    @Transactional
    public String issueRefreshToken(Usuario usuario, boolean recordarSesion) {
        String raw = generateRaw();
        String hash = sha256Hex(raw);
        Duration ttl = recordarSesion ? refreshTtlRecordado : refreshTtlSesion;

        RefreshToken rt = new RefreshToken();
        rt.usuario = usuario;
        rt.tokenHash = hash;
        rt.expiraEn = Instant.now().plus(ttl);
        rt.persist();

        return raw;
    }

    @Transactional
    public Optional<String> rotateRefreshToken(String rawOld) {
        String hashOld = sha256Hex(rawOld);
        // El UPDATE condicionado decide en la base quién gasta el token: de varias peticiones
        // simultáneas (también en réplicas distintas) solo una ve una fila modificada.
        int gastados = RefreshToken.update(
                "revocadoEn = ?1 WHERE tokenHash = ?2 AND revocadoEn IS NULL AND expiraEn > ?1",
                Instant.now(),
                hashOld);
        if (gastados == 0) {
            return Optional.empty();
        }
        RefreshToken old = RefreshToken.find("tokenHash", hashOld).firstResult();

        // Determine original TTL by expiry span; approximate with recordado TTL (best effort)
        Duration originalSpan = Duration.between(old.createdAt, old.expiraEn);
        String rawNew = generateRaw();
        RefreshToken rt = new RefreshToken();
        rt.usuario = old.usuario;
        rt.tokenHash = sha256Hex(rawNew);
        rt.expiraEn = Instant.now().plus(originalSpan);
        rt.persist();

        return Optional.of(rawNew);
    }

    /** Revoca el token y devuelve su usuario; vacío si no existe o ya estaba revocado. */
    @Transactional
    public Optional<Long> revokeRefreshToken(String rawToken) {
        String hash = sha256Hex(rawToken);
        RefreshToken rt = RefreshToken.find("tokenHash", hash).firstResult();
        if (rt == null || rt.revocadoEn != null) {
            return Optional.empty();
        }
        rt.revocadoEn = Instant.now();
        return Optional.of(rt.usuario.id);
    }

    @Transactional
    public void revokeAllRefreshTokensForUser(Long usuarioId) {
        RefreshToken.update("revocadoEn = ?1 WHERE usuario.id = ?2 AND revocadoEn IS NULL", Instant.now(), usuarioId);
    }

    public Optional<Usuario> findUsuarioByRefreshToken(String rawToken) {
        String hash = sha256Hex(rawToken);
        RefreshToken rt = RefreshToken.find("tokenHash", hash).firstResult();
        if (rt == null || rt.revocadoEn != null || rt.expiraEn.isBefore(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(rt.usuario);
    }

    // ---------- One-time tokens ----------

    @Transactional
    public String issueOneTimeToken(Usuario usuario, TipoToken tipo, Duration ttl, String emailDestino) {
        String raw = generateRaw();
        String hash = sha256Hex(raw);

        TokenUsuario tu = new TokenUsuario();
        tu.usuario = usuario;
        tu.tipo = tipo;
        tu.tokenHash = hash;
        tu.emailDestino = emailDestino;
        tu.expiraEn = Instant.now().plus(ttl);
        tu.persist();

        // Never log the raw token value — log only the event
        return raw;
    }

    public Duration verificacionTtl() {
        return verificacionTtl;
    }

    public Duration resetTtl() {
        return resetTtl;
    }

    public Duration invitacionTtl() {
        return invitacionTtl;
    }

    @Transactional
    public Long consumeOneTimeToken(String rawToken, TipoToken expectedTipo) {
        TokenUsuario tu = consumeOneTimeToken(rawToken, Set.of(expectedTipo));
        return tu == null ? null : tu.usuario.id;
    }

    /** Gasta un token de cualquiera de los tipos indicados; {@code null} si no es utilizable. */
    @Transactional
    public TokenUsuario consumeOneTimeToken(String rawToken, Set<TipoToken> expectedTipos) {
        String hash = sha256Hex(rawToken);
        // Como en rotateRefreshToken: de varias peticiones a la vez, la base deja gastarlo a una sola.
        int gastados = TokenUsuario.update(
                "usadoEn = ?1 WHERE tokenHash = ?2 AND tipo IN ?3 AND usadoEn IS NULL AND expiraEn > ?1",
                Instant.now(),
                hash,
                expectedTipos);
        return gastados == 0 ? null : TokenUsuario.find("tokenHash", hash).firstResult();
    }

    /** Gasta los tokens pendientes de ese tipo: solo debe valer el último que se emita. */
    @Transactional
    public void invalidarPendientes(Long usuarioId, TipoToken tipo) {
        TokenUsuario.update(
                "usadoEn = ?1 WHERE usuario.id = ?2 AND tipo = ?3 AND usadoEn IS NULL", Instant.now(), usuarioId, tipo);
    }

    /** Gasta todos los enlaces pendientes del usuario, sea cual sea su tipo. */
    @Transactional
    public void invalidarPendientes(Long usuarioId) {
        TokenUsuario.update("usadoEn = ?1 WHERE usuario.id = ?2 AND usadoEn IS NULL", Instant.now(), usuarioId);
    }

    /** Returns the most recent TokenUsuario for the given user/type (may be null). */
    public TokenUsuario findLatestToken(Long usuarioId, TipoToken tipo) {
        return TokenUsuario.find("usuario.id = ?1 AND tipo = ?2 ORDER BY createdAt DESC", usuarioId, tipo)
                .firstResult();
    }

    // ---------- Utilities ----------

    private static String generateRaw() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String raw) {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            var bytes = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            var sb = new StringBuilder(64);
            for (byte b : bytes) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public long accessTokenTtlSeconds() {
        return ACCESS_TOKEN_TTL_SECONDS;
    }
}
