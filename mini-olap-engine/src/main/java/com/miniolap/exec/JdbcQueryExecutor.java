package com.miniolap.exec;

import com.miniolap.model.DataTable;
import com.miniolap.sql.ParameterizedSql;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于标准 JDBC 的参数化 SQL 执行器，带查询超时与最大行数保护。
 */
public class JdbcQueryExecutor {

    private final int queryTimeoutSeconds;
    private final int maxRows;

    public JdbcQueryExecutor() {
        this(30, 50_000);
    }

    public JdbcQueryExecutor(int queryTimeoutSeconds, int maxRows) {
        this.queryTimeoutSeconds = queryTimeoutSeconds;
        this.maxRows = maxRows;
    }

    public DataTable execute(DataSource dataSource, ParameterizedSql psql) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return execute(conn, psql);
        }
    }

    public DataTable execute(Connection conn, ParameterizedSql psql) throws SQLException {
        DataTable table = new DataTable();
        try (PreparedStatement ps = conn.prepareStatement(psql.getSql())) {
            if (queryTimeoutSeconds > 0) {
                ps.setQueryTimeout(queryTimeoutSeconds);
            }
            if (maxRows > 0) {
                ps.setMaxRows(maxRows);
            }
            List<Object> args = psql.getArgs();
            for (int i = 0; i < args.size(); i++) {
                ps.setObject(i + 1, args.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();
                String[] labels = new String[colCount];
                for (int i = 0; i < colCount; i++) {
                    labels[i] = meta.getColumnLabel(i + 1);
                }
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>(colCount);
                    for (int i = 0; i < colCount; i++) {
                        row.put(labels[i], rs.getObject(i + 1));
                    }
                    table.addRow(row);
                }
            }
        }
        return table;
    }
}
