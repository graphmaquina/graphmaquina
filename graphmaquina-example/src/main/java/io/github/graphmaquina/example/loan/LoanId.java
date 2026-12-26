package io.github.graphmaquina.example.loan;

import lombok.NonNull;

/** Identifies a {@link Loan}; it prints as the text it holds. */
public record LoanId(@NonNull String value) {

    @Override
    public String toString() {
        return value;
    }
}
