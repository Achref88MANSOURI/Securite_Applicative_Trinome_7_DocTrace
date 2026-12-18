package com.doctrace.core.store;

import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import java.util.Optional;

/** Accounts, roles and clearances (M2). */
public interface AccountDirectory {

    /** Creates or replaces the account for its user id. */
    void save(Account account);

    Optional<Account> find(UserId userId);
}
