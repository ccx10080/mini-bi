package com.miniolap.compute;

import com.miniolap.model.DataTable;
import com.miniolap.model.OlapQuery;

/**
 * 内存二次计算算子统一接口，支持无状态链式组合。
 */
public interface TableOperator {
    DataTable apply(DataTable table, OlapQuery query);
}
