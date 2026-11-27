package com.atlantic.crm.equipment;
import java.util.Locale;
import static com.atlantic.crm.equipment.EquipmentModel.*;
import static com.atlantic.crm.equipment.EquipmentErrors.*;
final class EquipmentInput {
    private EquipmentInput(){}
    private static String text(String raw,int max,boolean required){
        if(raw==null){if(required)throw bad();return null;}
        if(raw.codePoints().anyMatch(Character::isISOControl))throw bad();
        String value=raw.strip();
        if(value.isEmpty()||value.length()>max)throw bad();
        return value;
    }
    static Register register(Register r){
        if(r==null||r.customerId()==null)throw bad();
        return new Register(r.customerId(),text(r.model(),120,true),text(r.serial(),128,false));
    }
    static Filter filter(Filter f){
        if(f==null||f.limit()<1||f.limit()>100)throw bad();
        String model=text(f.model(),120,false),serial=text(f.serial(),128,false);
        if(f.customerId()==null&&model==null&&serial==null)throw bad();
        return new Filter(f.customerId(),model==null?null:model.toLowerCase(Locale.ROOT),serial,f.limit(),f.cursor());
    }
    static String key(String key){
        if(key==null||key.isEmpty()||key.length()>128||key.chars().anyMatch(c->c<33||c>126))throw bad();
        return key;
    }
}