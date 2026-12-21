package com.finance.infrastructure.pdf;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ujjivan narrations: {@code UPI/DR/<12-digit RRN>/<payee name>/<bank code>/<handle>/<note>} and
 * {@code NACH_DR/<payee>/ON <yyyymmdd>}. The reference, bank code, note and date are noise to the user; what is
 * left is the payee name the bank prints (truncated by the bank, so sometimes cut short). A well-known brand in the
 * handle or name is shown by its proper name.
 */
@Component
public class UjjivanDescriptionCleaner implements DescriptionCleaner {

    private static final Pattern UPI_NARRATION = Pattern.compile("^UPI/(?:DR|CR)/\\d+/(.+)$");
    private static final Pattern NACH_NARRATION = Pattern.compile("^NACH_(?:DR|CR)/(.+?)(?:/ON\\s*\\d*)?$");

    private final MerchantNameResolver merchantNameResolver;

    public UjjivanDescriptionCleaner(MerchantNameResolver merchantNameResolver) {
        this.merchantNameResolver = merchantNameResolver;
    }

    @Override
    public String bankName() {
        return "UJJIVAN";
    }

    @Override
    public Optional<String> clean(String rawDescription) {
        String text = rawDescription.trim();
        Matcher upi = UPI_NARRATION.matcher(text);
        if (upi.matches()) {
            String[] parts = upi.group(1).split("/");
            String name = parts[0].trim().replaceAll("\\s+", " ");
            if (name.isEmpty()) {
                return Optional.empty();
            }
            String handle = parts.length > 2 ? parts[2].trim() : "";
            String shown = merchantNameResolver.resolve(handle)
                    .or(() -> merchantNameResolver.resolve(name))
                    .orElse(name);
            return Optional.of("UPI: " + shown);
        }
        Matcher nach = NACH_NARRATION.matcher(text);
        if (nach.matches() && !nach.group(1).isBlank()) {
            return Optional.of("Auto-debit: " + nach.group(1).trim());
        }
        return Optional.empty();
    }
}
