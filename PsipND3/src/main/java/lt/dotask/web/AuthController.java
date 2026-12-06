package lt.dotask.web;

import lt.dotask.security.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AccountService accounts;

    public AuthController(AccountService accounts) { this.accounts = accounts; }
    public record Credentials(String username, String password) { }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public void register(@RequestBody Credentials input) { accounts.register(input.username(), input.password()); }

    @PostMapping("/login")
    public AccountService.Token login(@RequestBody Credentials input) { return accounts.login(input.username(), input.password()); }
}
