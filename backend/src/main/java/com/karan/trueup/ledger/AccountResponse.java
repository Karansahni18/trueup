package com.karan.trueup.ledger;

import java.util.UUID;

public record AccountResponse(UUID id, String code, String name, String type, String currency) {
}