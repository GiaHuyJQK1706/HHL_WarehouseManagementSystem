package com.hhl.wms.common.validation;

import com.hhl.wms.common.ErrorCode;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Map;

/** Cầu nối Bean Validation → {@link OrderInputValidator} cho {@link ValidParty}. */
public class PartyConstraintValidator implements ConstraintValidator<ValidParty, PartyInput> {

    @Override
    public boolean isValid(PartyInput value, ConstraintValidatorContext ctx) {
        Map<PartyField, ErrorCode> errors = OrderInputValidator.validateParty(value);
        if (errors.isEmpty()) {
            return true;
        }
        // Bỏ violation mặc định (gắn vào cả object) và tạo 1 violation cho từng field con, message
        // là mã SYSS. Mã lỗi chỉ là chuỗi cố định nên không có rủi ro EL injection khi làm
        // template.
        ctx.disableDefaultConstraintViolation();
        errors.forEach((field, code) ->
                ctx.buildConstraintViolationWithTemplate(code.code())
                        .addPropertyNode(field.jsonName())
                        .addConstraintViolation());
        return false;
    }
}
