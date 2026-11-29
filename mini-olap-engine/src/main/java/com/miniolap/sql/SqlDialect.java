package com.miniolap.sql;

/**
 * 数据库方言抽象，用于标识符安全转义。
 */
public enum SqlDialect {
    MYSQL("`", "`"),
    POSTGRESQL("\"", "\""),
    CLICKHOUSE("`", "`"),
    ORACLE("\"", "\"");

    private final String openQuote;
    private final String closeQuote;

    SqlDialect(String openQuote, String closeQuote) {
        this.openQuote = openQuote;
        this.closeQuote = closeQuote;
    }

    public String quote(String identifier) {
        if (identifier == null || !identifier.matches("^[a-zA-Z_][a-zA-Z0-9_]*$")) {
            throw new IllegalArgumentException("Unsafe SQL identifier: " + identifier);
        }
        return openQuote + identifier + closeQuote;
    }
}
