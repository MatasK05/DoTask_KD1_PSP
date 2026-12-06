# Project-wide coding instructions

These rules apply to the existing DoTask Java server, the Android client and any future C# project in this repository. A reference to C# does not request a port. Use the idioms of the language you are editing. Keep existing Lithuanian identifiers and established naming conventions.

## Put behavior with the object that owns it

- Before adding a class, name its responsibility, the information it owns and the decision it makes. Move a business decision to the object best placed to make it. For example, a planning calendar knows which gaps are free; a controller should not inspect its session list and calculate gaps itself.
- Encapsulate state changes that must preserve a rule. Prefer a named operation that either succeeds or leaves the object unchanged over several public setters that can leave it half-updated. Do not expose mutable internal lists for callers to repair.
- Use an immutable value when the concept is defined by its values (a time window or planning limits). Keep identity explicit where it matters (a task, user or workspace). A Java record or C# record is enough for a request or result that only carries data; do not make a hierarchy out of DTOs or database rows.
- Compose objects with different responsibilities. A planning application service can load scoped inputs, ask the planner for a result and persist it in one transaction. The planner owns allocation; the service need not learn its algorithm. A short sequence of steps inside the right object is fine.
- Use polymorphism where two real behaviors must be interchangeable. In DoTask, pass the desired Java `Comparator<Task>` to the same allocator; in C# the equivalent may be `IComparer<T>`. Prefer this to repeated switches on the ordering mode. A single choice at the application boundary is fine. Reuse an existing interface or function when it already expresses the contract.
- Prefer composition and constructor injection to inheritance or global mutable state. Inherit only for a genuine “is a” relationship: the subtype must accept the same valid inputs, keep the same guarantees and work wherever the base type is expected. Do not derive a class just to reuse a few lines.

## Boundaries, SOLID and DRY

- Keep UI, application workflows, domain rules and storage distinct. Android screens and HTTP controllers handle input and feedback; the server decides access and scheduling. Use the existing packages and components before adding layers.
- In DoTask, both clients sign in through the same API. The server verifies credentials against PostgreSQL and checks the account's current workspace membership and role for protected operations. The client can hold a token; a cached identity or a hidden button does not grant access. A new server account must work without changing or rebuilding either client.
- Give a class one reason to change (SRP). Support known variation without editing stable rules (OCP). Keep substitutes compatible (LSP) and interfaces small enough that each consumer uses their operations (ISP). Keep domain code independent of Spring, JDBC, Android UI or a C# persistence framework (DIP).
- Keep each business rule authoritative in one place. A client may catch obvious input mistakes for feedback, but the server enforces the rule. Extract shared code when it represents the same decision; similar-looking code for different concepts may belong apart.
- Prefer descriptive names, explicit units and focused methods. A concrete class or a pure helper is appropriate when no interchangeable collaborator exists. Avoid service locators, generic base services, a factory per class or an interface per implementation.

## Loops and control flow

- Prefer guard clauses and early exits. Aim for at most two nested control-flow levels per method when practical. Three nested loops are a reason to examine the algorithm, not a reason to hide it in streams or LINQ.
- Before rescanning a collection, consider grouping once or using a map or set. Preserve ordering, duplicates, tie-breaks and boundary behavior. Extract a named operation when it explains a phase of the algorithm; a chain of tiny forwarding methods is not an improvement.

## Patterns, refactoring and verification

- For PSIP tasks, implement the patterns explicitly required by that assignment. Otherwise pick a pattern for a concrete problem. For a meaningful choice, explain what varies, what stays stable, and the test that would catch a bad change. An outline of textbook patterns is not evidence.
- Read the applicable brief, repository instructions and relevant code. Record current behavior and run its tests before changing it. Preserve user edits, public contracts, data and tests. Make the smallest coherent change; document an intentional change such as requiring authenticated access.
- Do not rewrite working classes to demonstrate OOP. For new variation, first try the existing extension point. When changing a collaborator or adding a strategy, test the observable result and rerun the previous cases against their original policy.
- Build and test the affected projects. Keep meaningful integration tests when behavior crosses HTTP, identity, persistence or a transaction. Report what actually ran, failures and limitations; distinguish a verified result from a design goal.
- Write short comments where they explain a rule or a non-obvious choice. Prefer Lithuanian for DoTask UI, errors, comments and documentation; follow the existing code's naming language. Avoid decorative banners, comments that narrate syntax and unrelated formatting changes.
