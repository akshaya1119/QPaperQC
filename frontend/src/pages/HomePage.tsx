import { Link } from 'react-router-dom';
import ThemeToggle from '../components/ThemeToggle';
import './HomePage.css';

const CONTACT = 'mailto:sudhanshu@axiomcode.in?subject=QPaperQC%20demo';

const STEPS = [
  ['Receive', 'Upload the scanned manuscript (PDF or images) with its subject, program and paper language.'],
  ['Extract', 'AI reads each page like a person would, including diagrams and maths, and saves every question and option.'],
  ['Check', 'Run the quality rules. Each error is listed with its severity and a suggested correction.'],
  ['Jumble', 'Generate copies by page, question and option order, with an answer key for each copy.'],
  ['Export', 'Download print-ready InDesign files, Excel error reports and answer keys.'],
];

const FEATURES = [
  ['Bilingual papers', 'English and regional-language versions are paired question by question and checked separately.'],
  ['16 quality rules', 'Exact rules for numbering, options and structure; AI for meaning, relevance and language, with high-risk flags checked twice.'],
  ['Question and option jumbling', 'Multiple copies with answer keys. “All of the above”-style options stay in their fixed position.'],
  ['Reviewers decide', 'QPaperQC flags issues and suggests corrections. Your reviewers approve, and every decision is logged.'],
  ['Your data kept separate', 'Each organisation’s data lives in its own database, never shared with another.'],
  ['Full audit trail', 'Every action is recorded with who did it and when. Master data is versioned, never deleted.'],
];

/** Public homepage at qpaperqc.com for visitors who aren't signed in. */
export default function HomePage() {
  return (
    <div className="qhome">
      <header className="qhome__bar">
        <div className="qhome__wrap qhome__bar-inner">
          <Link to="/" className="qhome__brand">
            <img src="/images/logo.jpg" alt="" />
            <span>QPaperQC</span>
          </Link>
          <nav className="qhome__nav">
            <a href="#how" className="qhome__navlink">How it works</a>
            <a href="#features" className="qhome__navlink">Features</a>
            <ThemeToggle />
            <Link to="/login" className="qhome__btn qhome__btn--primary">Sign in</Link>
          </nav>
        </div>
      </header>

      <main>
        <section className="qhome__wrap qhome__hero">
          <p className="qhome__eyebrow">Manuscript processing &amp; smart audit</p>
          <h1>Quality control for exam papers, from scanned manuscript to print-ready sets.</h1>
          <p className="qhome__lede">
            QPaperQC reads handwritten and bilingual question papers, checks them against 16 quality rules, and produces jumbled
            question sets with answer keys, ready for print in Adobe InDesign.
          </p>
          <ul className="qhome__points">
            <li>English, Hindi, Gujarati, Marathi</li>
            <li>75–150+ questions per paper</li>
            <li>Every AI flag reviewed by people</li>
          </ul>
          <div className="qhome__ctas">
            <a href={CONTACT} className="qhome__btn qhome__btn--primary qhome__btn--lg">Book a demo</a>
            <Link to="/login" className="qhome__btn qhome__btn--lg">Sign in</Link>
          </div>
        </section>

        <section id="how" className="qhome__band">
          <div className="qhome__wrap">
            <h2>How it works</h2>
            <ol className="qhome__steps">
              {STEPS.map(([title, text], i) => (
                <li key={title}>
                  <span className="qhome__num">{i + 1}</span>
                  <h3>{title}</h3>
                  <p>{text}</p>
                </li>
              ))}
            </ol>
          </div>
        </section>

        <section id="features" className="qhome__wrap qhome__section">
          <h2>Secure, auditable and repeatable</h2>
          <div className="qhome__grid">
            {FEATURES.map(([title, text]) => (
              <div key={title} className="qhome__card">
                <h3>{title}</h3>
                <p>{text}</p>
              </div>
            ))}
          </div>
        </section>

        <section className="qhome__wrap qhome__section">
          <div className="qhome__cta">
            <h2>Bring a sample paper</h2>
            <p>We’ll show you extraction, quality checks and jumbling on it.</p>
            <a href={CONTACT} className="qhome__btn qhome__btn--invert qhome__btn--lg">Book a demo</a>
          </div>
        </section>
      </main>

      <footer className="qhome__footer">
        <div className="qhome__wrap qhome__footer-inner">
          <span>
            A product of <a href="https://www.axiomcode.in/solutions/qpaperqc" className="qhome__strong">AxiomCode</a> ·{' '}
            <a href="mailto:sudhanshu@axiomcode.in">sudhanshu@axiomcode.in</a>
          </span>
          <span>Data hosted in India</span>
        </div>
      </footer>
    </div>
  );
}
