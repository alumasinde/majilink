-- Every STK push the customer starts for a payment is kept, so a callback for an
-- earlier prompt is still matched after the customer retried.
CREATE TABLE IF NOT EXISTS mpesa_requests (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    payment_id BIGINT UNSIGNED NOT NULL,
    checkout_request_id VARCHAR(80) NOT NULL,
    amount DECIMAL(10,2) NOT NULL,
    phone VARCHAR(20) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_mpesa_requests_checkout (checkout_request_id),
    KEY idx_mpesa_requests_payment (payment_id),
    CONSTRAINT fk_mpesa_requests_payment FOREIGN KEY (payment_id) REFERENCES payments (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO mpesa_requests (payment_id, checkout_request_id, amount, phone)
SELECT id, mpesa_checkout_request_id, amount, phone FROM payments WHERE mpesa_checkout_request_id IS NOT NULL;

-- One earning, one commission and one refund entry per order and vendor: the
-- database itself now refuses a double credit, even under concurrent requests.
-- Payout rows carry no order_id (NULL), which a unique key allows many of.
ALTER TABLE wallet_transactions
    ADD UNIQUE KEY uq_wtx_vendor_order_type (vendor_id, order_id, type_id);

-- Moving money (mark paid, refund) is separate from viewing payments, so the
-- read-only support role can no longer credit wallets.
INSERT IGNORE INTO permissions (name, description) VALUES ('payments.manage', 'Mark payments paid and refund them');

INSERT IGNORE INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name = 'payments.manage' WHERE r.name = 'admin';
