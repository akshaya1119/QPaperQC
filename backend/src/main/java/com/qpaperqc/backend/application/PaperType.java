package com.qpaperqc.backend.application;

/** The paper types a Paper Config can declare (DB CHECK constraint: V25, widened by V44).
 * MIXED = several languages, e.g. translated Hindi/English sections plus Sanskrit and Urdu
 * alternative sections; its Field1 lists every language. Page Count Master accepts only SINGLE and
 * BILINGUAL — there is no typesetting layout for mixed papers yet. */
public enum PaperType {
    SINGLE,
    BILINGUAL,
    MIXED
}
