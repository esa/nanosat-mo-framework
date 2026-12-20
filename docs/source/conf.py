# Configuration file for the Sphinx documentation builder.
#
# This file only contains a selection of the most common options. For a full
# list see the documentation:
# http://www.sphinx-doc.org/en/master/config

# -- Path setup --------------------------------------------------------------

# If extensions (or modules to document with autodoc) are in another directory,
# add these directories to sys.path here. If the directory is relative to the
# documentation root, use os.path.abspath to make it absolute, like shown here.
#
import os
# import sys
# sys.path.insert(0, os.path.abspath('.'))


# -- Project information -----------------------------------------------------

project = 'Nanosat MO Framework'
copyright = '2021-2026, European Space Agency'
author = 'Cesar Coelho, Dominik Marszk, Yannick Lavan'

# No release is set: Read the Docs shows the version of the branch or tag
# that it builds, so the version is not kept here as well

# -- General configuration ---------------------------------------------------

# Add any Sphinx extension module names here, as strings. They can be
# extensions coming with Sphinx (named 'sphinx.ext.*') or your custom
# ones.
extensions = [
    'javasphinx',
    'sphinxcontrib.mermaid',
    'sphinx_tabs.tabs',
]

# Add any paths that contain templates here, relative to this directory.
templates_path = ['_templates']

# List of patterns, relative to source directory, that match files and
# directories to ignore when looking for source files.
# This pattern also affects html_static_path and html_extra_path.
exclude_patterns = []


# -- Options for HTML output -------------------------------------------------

# The theme to use for HTML and HTML Help pages.  See the documentation for
# a list of builtin themes.
#
html_theme = 'sphinx_rtd_theme'
html_theme_options = {
    'collapse_navigation': False,
}
# Add any paths that contain custom static files (such as style sheets) here,
# relative to this directory. They are copied after the builtin static files,
# so a file named "default.css" will overwrite the builtin "default.css".
html_static_path = []

def setup(app):
    if not os.path.exists("./javadoc-cache"):
        os.makedirs("./javadoc-cache")
    os.system("javasphinx-apidoc -u -c ./javadoc-cache -o ./javadoc --title='NMF Javadoc' ../../")
    # Scope the cleanup of generated *Test* apidoc stubs to the javadoc output
    # directory only. A bare "find ." here deletes every *Test* file in whatever
    # the current working directory happens to be, which wipes the repository's
    # own test sources when Sphinx is run from the repo root.
    os.system("find ./javadoc -name '*Test*' -delete")
