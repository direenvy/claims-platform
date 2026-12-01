package com.claimsplatform.claims.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Stores a {@link ClaimReference} as the string humans quote, while keeping the value
 * object in the model.
 *
 * <p>Reading goes through the record's constructor, so a malformed reference in the
 * database fails loudly on load rather than propagating as a plausible-looking string.
 */
@Converter
public class ClaimReferenceConverter implements AttributeConverter<ClaimReference, String> {

    @Override
    public String convertToDatabaseColumn(ClaimReference reference) {
        return reference == null ? null : reference.value();
    }

    @Override
    public ClaimReference convertToEntityAttribute(String value) {
        return value == null ? null : new ClaimReference(value);
    }
}
