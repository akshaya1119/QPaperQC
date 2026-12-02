import { useState } from 'react';
import HelpButton from '../components/HelpButton';
import ErrorRuleMasterPage from './ErrorRuleMasterPage';
import ExamTypeMasterPage from './ExamTypeMasterPage';
import ExamTypeNameMasterPage from './ExamTypeNameMasterPage';
import GroupMasterPage from './GroupMasterPage';
import JumblingMasterPage from './JumblingMasterPage';
import PageCountMasterPage from './PageCountMasterPage';
import PaperConfigMasterPage from './PaperConfigMasterPage';
import PinnedOptionMasterPage from './PinnedOptionMasterPage';
import ProgramMasterPage from './ProgramMasterPage';
import SessionMasterPage from './SessionMasterPage';
import SeverityMasterPage from './SeverityMasterPage';
import SubjectMasterPage from './SubjectMasterPage';
import UserMasterPage from './UserMasterPage';

const TABS = [
  { key: 'groups', label: 'Groups' },
  { key: 'users', label: 'Users' },
  { key: 'session', label: 'Session' },
  { key: 'exam-type-name', label: 'Exam Type Name' },
  { key: 'exam-type', label: 'Examination Type' },
  { key: 'program', label: 'Program' },
  { key: 'error-rules', label: 'Error Rules' },
  { key: 'pinned-options', label: 'Pinned Options' },
  { key: 'severity', label: 'Severity' },
  { key: 'paper-config', label: 'Paper Config' },
  { key: 'page-count', label: 'Page Count' },
  { key: 'extraction-config', label: 'Extraction Configuration' },
  { key: 'jumbling-config', label: 'Jumbling Master' },
  { key: 'template-config', label: 'Template Configuration' },
  { key: 'subject', label: 'Subject' },
  { key: 'template', label: 'Template' },
] as const;

type TabKey = (typeof TABS)[number]['key'];

const BUILT_TABS = new Set<TabKey>([
  'groups',
  'users',
  'session',
  'exam-type-name',
  'exam-type',
  'program',
  'error-rules',
  'pinned-options',
  'severity',
  'paper-config',
  'page-count',
  'subject',
  'jumbling-config',
]);

export default function MastersPage() {
  const [activeTab, setActiveTab] = useState<TabKey>('groups');
  const activeLabel = TABS.find((tab) => tab.key === activeTab)?.label ?? '';

  return (
    <div className="masters-page">
      <div className="masters-page__tabs" role="tablist">
        {TABS.map((tab) => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={activeTab === tab.key}
            className={
              activeTab === tab.key ? 'masters-page__tab masters-page__tab--active' : 'masters-page__tab'
            }
            onClick={() => setActiveTab(tab.key)}
          >
            {tab.label}
          </button>
        ))}
      </div>

      <div className="masters-page__panel">
        <div className="masters-page__panel-title">
          {activeLabel}
          <HelpButton topicKey={`masters:${activeTab}`} />
        </div>
        {activeTab === 'groups' && <GroupMasterPage />}
        {activeTab === 'users' && <UserMasterPage />}
        {activeTab === 'session' && <SessionMasterPage />}
        {activeTab === 'exam-type-name' && <ExamTypeNameMasterPage />}
        {activeTab === 'exam-type' && <ExamTypeMasterPage />}
        {activeTab === 'program' && <ProgramMasterPage />}
        {activeTab === 'error-rules' && <ErrorRuleMasterPage />}
        {activeTab === 'pinned-options' && <PinnedOptionMasterPage />}
        {activeTab === 'severity' && <SeverityMasterPage />}
        {activeTab === 'paper-config' && <PaperConfigMasterPage />}
        {activeTab === 'page-count' && <PageCountMasterPage />}
        {activeTab === 'subject' && <SubjectMasterPage />}
        {activeTab === 'jumbling-config' && <JumblingMasterPage />}
        {!BUILT_TABS.has(activeTab) && <ComingSoon label={activeLabel} />}
      </div>
    </div>
  );
}

function ComingSoon({ label }: { label: string }) {
  return (
    <div className="masters-page__coming-soon">
      <h2>{label}</h2>
      <p>This master hasn't been built yet.</p>
    </div>
  );
}
