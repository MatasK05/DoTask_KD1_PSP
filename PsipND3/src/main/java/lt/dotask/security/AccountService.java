package lt.dotask.security;

import lt.dotask.domain.ValidationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Service
public class AccountService {
    static final String ISSUER = "dotask";
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final JwtEncoder tokens;

    public AccountService(JdbcTemplate jdbc, PasswordEncoder passwords, JwtEncoder tokens) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.tokens = tokens;
    }

    public static String username(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public void register(String input, String password) {
        String name = username(input);
        if (!name.matches("[a-z0-9._-]{3,60}")) {
            throw new ValidationException("Vardui naudokite 3–60 lotyniškų raidžių, skaitmenų arba . _ -");
        }
        try {
            jdbc.update("INSERT INTO app_account(username,password_hash) VALUES (?,?)", name, hash(password));
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Toks prisijungimo vardas užimtas.");
        }
    }

    public boolean seedAccount(long id, String name, String password) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM app_account WHERE id=?", Integer.class, id) > 0) return false;
        jdbc.update("INSERT INTO app_account(id,username,password_hash) VALUES (?,?,?)", id, name, hash(password));
        return true;
    }

    private String hash(String password) {
        if (password == null || password.isBlank() || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ValidationException("Slaptažodį turi sudaryti bent 8 simboliai ir daugiausia 72 UTF-8 baitai.");
        }
        return passwords.encode(password);
    }

    public record Token(String token, Instant expiresAt) { }
    private record Credential(long id, String hash) { }

    public Token login(String name, String password) {
        var account = jdbc.query("SELECT id,password_hash FROM app_account WHERE username=?",
                (row, i) -> new Credential(row.getLong(1), row.getString(2)), username(name)).stream().findFirst();
        if (account.isEmpty() || password == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, account.get().hash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Neteisingas vardas arba slaptažodis.");
        }
        Instant now = Instant.now();
        Instant expires = now.plus(Duration.ofHours(1));
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(Long.toString(account.get().id()))
                .issuedAt(now).expiresAt(expires).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return new Token(tokens.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(), expires);
    }
}
