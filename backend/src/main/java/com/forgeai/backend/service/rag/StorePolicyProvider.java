package com.forgeai.backend.service.rag;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Provides verified, approved store policies for ForgeAI.
 * These policies serve as immutable, verified facts about shipping, returns,
 * payments, tracking, and support.
 */
@Component
public class StorePolicyProvider {

    private final List<KnowledgeItem> policies;

    public StorePolicyProvider() {
        this.policies = initializePolicies();
    }

    private List<KnowledgeItem> initializePolicies() {
        List<KnowledgeItem> list = new ArrayList<>();

        // 1. Shipping & Delivery
        list.add(new KnowledgeItem(
                "policy-shipping",
                "Store Shipping & Delivery Policy",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Shipping & Delivery Policy:\n" +
                "- Coverage: Pan-India delivery covering major cities and regional pin codes.\n" +
                "- Shipping Fee: 100% Free Shipping on all orders across the ForgeAI marketplace.\n" +
                "- Delivery Timeline: Standard orders are delivered within 3 to 5 business days after order confirmation.\n" +
                "- Courier Partners: Reliable national logistics partners with end-to-end package tracking.",
                Map.of(
                        "policyType", "SHIPPING",
                        "keywords", "shipping delivery free shipping pan india courier timeline delivery time dispatch"
                )
        ));

        // 2. Returns & Refunds
        list.add(new KnowledgeItem(
                "policy-returns",
                "Store Returns & Refund Policy",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Returns & Refund Policy:\n" +
                "- Return Window: 7 days from the date of product delivery.\n" +
                "- Eligibility: Eligible for damaged, defective, or incorrectly shipped items. Must be in original packaging with tags.\n" +
                "- Refund Process: Refunds are initiated within 24 to 48 hours of return quality inspection.\n" +
                "- Refund Timeline: Credited back to the original payment method within 5 to 7 business days.\n" +
                "- Replacement: Customers can request a free replacement for defective cookware or culinary items.",
                Map.of(
                        "policyType", "RETURNS",
                        "keywords", "return refund exchange replace return policy money back cancellation damaged item"
                )
        ));

        // 3. Payment & Security
        list.add(new KnowledgeItem(
                "policy-payments",
                "Store Payment & Transaction Security Policy",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Payment & Security Policy:\n" +
                "- Payment Gateway: 100% secure online payment processing powered by Razorpay.\n" +
                "- Accepted Methods: Credit Cards (Visa, MasterCard, RuPay), Debit Cards, UPI (Google Pay, PhonePe, Paytm, BHIM), and Net Banking across all major banks.\n" +
                "- Security: 256-bit SSL encryption; PCI-DSS Level 1 compliant gateway. Card numbers and UPI PINs are never stored on ForgeAI servers.\n" +
                "- Payment Verification: Real-time payment verification with automated order confirmation.",
                Map.of(
                        "policyType", "PAYMENT",
                        "keywords", "payment razorpay credit card debit card upi net banking secure payment google pay phonepe"
                )
        ));

        // 4. Order Tracking
        list.add(new KnowledgeItem(
                "policy-order-tracking",
                "Order Tracking & Status Guide",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Order Tracking Guide:\n" +
                "- How to Track: Log in to your ForgeAI account and navigate to the 'Orders' section from the top menu.\n" +
                "- Live Statuses: Orders transition sequentially through PENDING -> PROCESSING -> SHIPPED -> DELIVERED.\n" +
                "- Notifications: Real-time status updates and order timelines are visible on the Order Details page.\n" +
                "- Inquiries: If an order appears delayed or you have questions, customer support can verify shipment status.",
                Map.of(
                        "policyType", "TRACKING",
                        "keywords", "order tracking track order where is my order status shipment track delivery timeline"
                )
        ));

        // 5. Customer Support & Quality Assurance
        list.add(new KnowledgeItem(
                "policy-support",
                "Customer Support & Quality Assurance",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Support & Quality Assurance:\n" +
                "- Support Hours: 24/7 customer assistance via live AI chat and customer help desk.\n" +
                "- Product Authenticity: 100% genuine kitchenware, cookware, and culinary appliances sourced directly from verified manufacturers.\n" +
                "- Quality Guarantee: All items pass rigorous quality checks before packaging and dispatch.",
                Map.of(
                        "policyType", "SUPPORT",
                        "keywords", "support customer service help contact hours authenticity warranty quality guarantee"
                )
        ));

        return Collections.unmodifiableList(list);
    }

    public List<KnowledgeItem> getAllPolicies() {
        return policies;
    }
}
