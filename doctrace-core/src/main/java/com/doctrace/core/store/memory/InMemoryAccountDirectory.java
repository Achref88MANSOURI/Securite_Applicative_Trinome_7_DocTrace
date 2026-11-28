package com.doctrace.core.store.memory;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import com.doctrace.core.store.AccountDirectory;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Thread-safe, in-memory {@link AccountDirectory}. Lost on restart; used until PostgreSQL is added. */
public final class InMemoryAccountDirectory implements AccountDirectory {

    private final ConcurrentMap<UserId, Account> accounts = new ConcurrentHashMap<>();

    @Override
    public void save(Account account) {
        if (account == null) {
            throw new InvalidInputException("account is required");
        }
        accounts.put(account.userId(), account);
    }

    @Override
    public Optional<Account> find(UserId userId) {
        return userId == null ? Optional.empty() : Optional.ofNullable(accounts.get(userId));
    }
}
