package com.hhl.wms.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Áp quy tắc {@link OrderInputValidator} cho 1 field kiểu {@link PartyInput} của request body.
 *
 * <pre>{@code
 * record CreateOrderRequest(@ValidParty PartyInput supplier, @ValidParty PartyInput receiver) {}
 * }</pre>
 *
 * Mỗi lỗi gắn vào đúng field con (vd. {@code supplier.phone}) với message là mã SYSS, để {@code
 * GlobalExceptionHandler} trả về {@code errors[]}. Field {@code null} báo SYSS-0011 cho mọi field
 * bắt buộc. Không cần thêm {@code @Valid}/{@code @NotNull}.
 */
@Documented
@Constraint(validatedBy = PartyConstraintValidator.class)
// Chỉ FIELD/PARAMETER: trên record, nếu thêm METHOD thì Hibernate Validator kiểm cả accessor → lỗi
// bị nhân đôi.
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidParty {

    String message() default "SYSS-0002";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
