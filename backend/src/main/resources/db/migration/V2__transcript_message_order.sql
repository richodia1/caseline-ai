ALTER TABLE conversation_turn ADD COLUMN message_sequence INTEGER;
CREATE UNIQUE INDEX conversation_message_sequence ON conversation_turn(conversation_id, message_sequence);
