/* SPDX-License-Identifier: AGPL-3.0-only */
import { SovereignConversationWorkstation } from '@/components/conversation/sovereign-conversation-workstation';
import { GlobalSection } from '@/components/workspace/global-section';

export default function ConversationsPage() {
  return (
    <GlobalSection title="Conversations" description="What you and the engine said to each other, as the engine keeps it." segment="conversations">
      <SovereignConversationWorkstation />
    </GlobalSection>
  );
}
