package vn.rikkei.cinemabox.customer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.DuplicateException;

/** Nghiệp vụ quản lý khách hàng. */
@Service
@Transactional(readOnly = true)
public class CustomerService {

    private static final String DEFAULT_MEMBER_LEVEL = "STANDARD";

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    /** Tạo mới khách hàng với email duy nhất và hạng mặc định STANDARD. */
    @Transactional
    public CustomerResponse create(CreateCustomerRequest request) {
        String normalizedEmail = request.email().trim();
        if (customerRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateException("Email đã tồn tại trong hệ thống: " + normalizedEmail);
        }

        Customer customer = new Customer();
        customer.setFullName(request.fullName().trim());
        customer.setEmail(normalizedEmail);
        customer.setPhone(request.phone());
        customer.setMemberLevel(
                request.memberLevel() != null ? request.memberLevel() : DEFAULT_MEMBER_LEVEL);

        Customer saved = customerRepository.saveAndFlush(customer);
        return CustomerResponse.from(saved);
    }
}
