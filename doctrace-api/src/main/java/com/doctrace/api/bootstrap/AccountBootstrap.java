package com.doctrace.api.bootstrap;

import com.doctrace.core.id.UserId;
import com.doctrace.core.model.Account;
import com.doctrace.core.model.ConfidentialityLevel;
import com.doctrace.core.model.Role;
import com.doctrace.core.error.InvalidInputException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Loads administrator-maintained account mappings; request data never changes these records. */
public final class AccountBootstrap {

    private AccountBootstrap() {
    }

    /**
     * Reads UTF-8 lines in the form {@code OIDC-subject|ROLE[,ROLE...]|clearance|active}.
     * Blank lines and lines beginning with {@code #} are ignored.
     */
    public static List<Account> load(Path file) {
        if (file == null || !file.isAbsolute() || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new NotConfiguredException("Account configuration must be an absolute regular file");
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new NotConfiguredException("Account configuration could not be read", e);
        }

        List<Account> accounts = new ArrayList<>();
        Set<UserId> subjects = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] fields = line.split("\\|", -1);
            if (fields.length != 4) {
                throw invalidLine(i + 1);
            }
            try {
                UserId subject = new UserId(fields[0].strip());
                if (!subjects.add(subject)) {
                    throw invalidLine(i + 1);
                }
                String[] roleNames = fields[1].strip().split(",", -1);
                EnumSet<Role> roles = EnumSet.noneOf(Role.class);
                for (String roleName : roleNames) {
                    String normalized = roleName.strip();
                    if (normalized.isEmpty() || !roles.add(Role.valueOf(normalized))) {
                        throw invalidLine(i + 1);
                    }
                }
                int clearance = Integer.parseInt(fields[2].strip());
                if (clearance < ConfidentialityLevel.MIN_RANK || clearance > ConfidentialityLevel.MAX_RANK) {
                    throw invalidLine(i + 1);
                }
                String activeValue = fields[3].strip();
                if (!activeValue.equals("true") && !activeValue.equals("false")) {
                    throw invalidLine(i + 1);
                }
                accounts.add(new Account(subject, roles, new ConfidentialityLevel(clearance),
                        Boolean.parseBoolean(activeValue)));
            } catch (IllegalArgumentException | InvalidInputException e) {
                throw invalidLine(i + 1);
            }
        }
        if (accounts.isEmpty()) {
            throw new NotConfiguredException("Account configuration contains no accounts");
        }
        return List.copyOf(accounts);
    }

    private static NotConfiguredException invalidLine(int lineNumber) {
        return new NotConfiguredException("Invalid account configuration at line " + lineNumber);
    }
}
