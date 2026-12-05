package io.github.aw1y2z.sesame.data.modelFieldExt;


import android.content.Context;
import android.view.View;


import io.github.aw1y2z.sesame.data.ModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.common.SelectModelFieldFunc;
import io.github.aw1y2z.sesame.entity.IdAndName;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据结构说明
 * Map<String, Integer> 表示已选择的数据与已经设置的数量映射关系
 * List<? extends IdAndName> 需要选择的数据
 */
public class SelectAndCountModelField extends ModelField<Map<String, Integer>> implements SelectModelFieldFunc {

    private SelectListFunc selectListFunc;

    private List<? extends IdAndName> expandValue;

    /** 滑块数值范围，默认 0..100 */
    public final float valueRangeMin;
    public final float valueRangeMax;

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue) {
        this(code, name, value, expandValue, "SELECT_AND_COUNT", 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc) {
        this(code, name, value, selectListFunc, "SELECT_AND_COUNT", 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue, String description) {
        this(code, name, value, expandValue, description, 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc, String description) {
        this(code, name, value, selectListFunc, description, 0, 100);
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, List<? extends IdAndName> expandValue, String description, int min, int max) {
        super(code, name, value, description);
        this.valueRangeMin = (float) min;
        this.valueRangeMax = (float) max;
        this.expandValue = expandValue;
    }

    public SelectAndCountModelField(String code, String name, Map<String, Integer> value, SelectListFunc selectListFunc, String description, int min, int max) {
        super(code, name, value, description);
        this.valueRangeMin = (float) min;
        this.valueRangeMax = (float) max;
        this.selectListFunc = selectListFunc;
    }

    /**
     * 按选项名关键字设置单个选项的数量上限。命中时滑块上限用这个值，
     * 不改字段整体的 valueRangeMax（别的选项还得能拖到 100）。
     * 配上限的目的就是让小量程的选项好拖：0..100 的滑块上要停在 2 很难。
     */
    private final Map<String, Integer> nameLimits = new LinkedHashMap<>();

    public SelectAndCountModelField limitByName(String keyword, int max) {
        nameLimits.put(keyword, max);
        return this;
    }

    /** 选项名命中关键字就返回它的上限，否则返回字段上限 */
    public float maxForName(String optionName) {
        if (optionName != null) {
            for (Map.Entry<String, Integer> entry : nameLimits.entrySet()) {
                if (optionName.contains(entry.getKey())) {
                    return entry.getValue();
                }
            }
        }
        return valueRangeMax;
    }

    @Override
    public String getType() {
        return "SELECT_AND_COUNT";
    }

    public List<? extends IdAndName> getExpandValue() {
        return selectListFunc == null ? expandValue : selectListFunc.getList();
    }

    @Override
    public View getView(Context context) {
        return null;
    }

    @Override
    public void clear() {
        getValue().clear();
    }

    @Override
    public Integer get(String id) {
        return getValue().get(id);
    }

    @Override
    public void add(String id, Integer count) {
        getValue().put(id, count);
    }

    @Override
    public void remove(String id) {
        getValue().remove(id);
    }

    @Override
    public Boolean contains(String id) {
        return getValue().containsKey(id);
    }

        
        
        public interface SelectListFunc {
        List<? extends IdAndName> getList();
    }
}
