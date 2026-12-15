-- علامة "تكرار محتمل": لا نحذف تلقائيًا؛ نحيل للمراجعة ونربط بالمعاملة المشابهة.
ALTER TABLE transactions ADD COLUMN possible_duplicate_of UUID REFERENCES transactions(transaction_id) ON DELETE SET NULL;
CREATE INDEX tx_dup_lookup ON transactions(user_id, type, amount, occurred_at) WHERE deleted_at IS NULL;
