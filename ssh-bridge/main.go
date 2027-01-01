package main

import (
	"bufio"
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"slices"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
	"golang.org/x/crypto/ssh/knownhosts"
)

const (
	defaultPort            = "22"
	defaultTimeout         = 15 * time.Second
	exitStatusGrace        = 250 * time.Millisecond
	exitStatusCloseTimeout = 500 * time.Millisecond
)

var errProbeCaptured = errors.New("probe host key captured")

type config struct {
	probe          bool
	host           string
	port           string
	user           string
	knownHostsPath string
	identity       string // private key content, passed via env so it never touches disk
	password       string
	passphrase     string
	timeout        time.Duration
}

func main() {
	if err := run(os.Args[1:], os.Stdin, os.Stdout, os.Stderr); err != nil {
		fmt.Fprintf(os.Stderr, "restoid-ssh: %v\n", err)
		os.Exit(1)
	}
}

func run(args []string, stdin io.Reader, stdout, stderr io.Writer) error {
	if len(args) == 1 && args[0] == "-pubkey" {
		return printPublicKey(stdin, stdout)
	}

	cfg, err := parseConfig(args)
	if err != nil {
		return err
	}

	if cfg.probe {
		line, err := probeHostKey(cfg)
		if err != nil {
			return err
		}
		if cfg.knownHostsPath != "" {
			return os.WriteFile(cfg.knownHostsPath, []byte(line+"\n"), 0o600)
		}
		_, err = fmt.Fprintln(stdout, line)
		return err
	}

	return runSftpSubsystem(cfg, stdin, stdout, stderr)
}

func parseConfig(args []string) (config, error) {
	fs := flag.NewFlagSet("restoid-ssh", flag.ContinueOnError)
	fs.SetOutput(io.Discard)

	var (
		probe          = fs.Bool("probe", false, "probe server host key and write known_hosts entry")
		host           = fs.String("host", os.Getenv("RESTOID_SSH_HOST"), "SSH host")
		port           = fs.String("port", envOrDefault("RESTOID_SSH_PORT", defaultPort), "SSH port")
		user           = fs.String("user", os.Getenv("RESTOID_SSH_USER"), "SSH username")
		knownHostsPath = fs.String("known-hosts", os.Getenv("RESTOID_SSH_KNOWN_HOSTS"), "known_hosts file path")
		timeoutStr     = fs.String("timeout", envOrDefault("RESTOID_SSH_TIMEOUT", defaultTimeout.String()), "connect timeout")
	)

	if err := fs.Parse(args); err != nil {
		return config{}, err
	}

	normalizedHost := strings.TrimSpace(*host)
	normalizedHost = strings.TrimPrefix(normalizedHost, "[")
	normalizedHost = strings.TrimSuffix(normalizedHost, "]")
	if normalizedHost == "" {
		return config{}, errors.New("missing SSH host")
	}

	normalizedPort := strings.TrimSpace(*port)
	if normalizedPort == "" {
		normalizedPort = defaultPort
	}

	timeout, err := time.ParseDuration(strings.TrimSpace(*timeoutStr))
	if err != nil || timeout <= 0 {
		timeout = defaultTimeout
	}

	password := os.Getenv("RESTOID_SSH_PASSWORD")
	if password == "" {
		password = os.Getenv("SSHPASS")
	}

	cfg := config{
		probe:          *probe,
		host:           normalizedHost,
		port:           normalizedPort,
		user:           strings.TrimSpace(*user),
		knownHostsPath: strings.TrimSpace(*knownHostsPath),
		identity:       os.Getenv("RESTOID_SSH_IDENTITY"),
		password:       password,
		passphrase:     os.Getenv("RESTOID_SSH_KEY_PASSPHRASE"),
		timeout:        timeout,
	}

	if !cfg.probe && cfg.user == "" {
		return config{}, errors.New("missing SSH username")
	}

	return cfg, nil
}

// printPublicKey reads a private key from stdin and prints its authorized_keys line.
// Encrypted keys whose public part is unreadable without the passphrase print nothing.
func printPublicKey(stdin io.Reader, stdout io.Writer) error {
	keyData, err := io.ReadAll(io.LimitReader(stdin, 128*1024))
	if err != nil {
		return err
	}

	var pub ssh.PublicKey
	signer, err := ssh.ParsePrivateKey(keyData)
	var missing *ssh.PassphraseMissingError
	switch {
	case errors.As(err, &missing):
		if missing.PublicKey == nil {
			return nil
		}
		pub = missing.PublicKey
	case err != nil:
		return fmt.Errorf("failed to parse private key: %w", err)
	default:
		pub = signer.PublicKey()
	}

	_, err = stdout.Write(ssh.MarshalAuthorizedKey(pub))
	return err
}

func envOrDefault(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

func dialSSH(addr string, clientCfg *ssh.ClientConfig) (*ssh.Client, error) {
	dialer := &net.Dialer{
		Timeout:   clientCfg.Timeout,
		KeepAlive: 30 * time.Second,
	}
	conn, err := dialer.Dial("tcp", addr)
	if err != nil {
		return nil, err
	}

	if clientCfg.Timeout > 0 {
		_ = conn.SetDeadline(time.Now().Add(clientCfg.Timeout))
	}
	sshConn, chans, reqs, err := ssh.NewClientConn(conn, addr, clientCfg)
	if err != nil {
		_ = conn.Close()
		return nil, err
	}
	_ = conn.SetDeadline(time.Time{})

	return ssh.NewClient(sshConn, chans, reqs), nil
}

func probeHostKey(cfg config) (string, error) {
	addr := net.JoinHostPort(cfg.host, cfg.port)
	var capturedKey ssh.PublicKey

	clientCfg := &ssh.ClientConfig{
		User:    cfg.user,
		Timeout: cfg.timeout,
		// Negotiate raw host keys (never host certificates) so the recorded known_hosts
		// entry can be verified directly by knownhosts.New without a CA authority.
		HostKeyAlgorithms: []string{
			ssh.KeyAlgoED25519,
			ssh.KeyAlgoECDSA256,
			ssh.KeyAlgoECDSA384,
			ssh.KeyAlgoECDSA521,
			ssh.KeyAlgoRSASHA512,
			ssh.KeyAlgoRSASHA256,
			ssh.KeyAlgoRSA,
		},
		HostKeyCallback: func(_ string, _ net.Addr, key ssh.PublicKey) error {
			capturedKey = key
			return errProbeCaptured
		},
	}

	client, err := dialSSH(addr, clientCfg)
	if client != nil {
		_ = client.Close()
	}
	if capturedKey != nil {
		return knownhosts.Line([]string{knownhosts.Normalize(addr)}, capturedKey), nil
	}
	if err != nil {
		return "", fmt.Errorf("failed to probe host key from %s: %w", addr, err)
	}
	return "", fmt.Errorf("server %s did not present a host key", addr)
}

func runSftpSubsystem(cfg config, stdin io.Reader, stdout, stderr io.Writer) error {
	if cfg.knownHostsPath == "" {
		return errors.New("missing known_hosts file path")
	}

	hostKeyCallback, err := knownhosts.New(cfg.knownHostsPath)
	if err != nil {
		return fmt.Errorf("failed to load known_hosts: %w", err)
	}

	authMethods, err := buildAuthMethods(cfg)
	if err != nil {
		return err
	}

	addr := net.JoinHostPort(cfg.host, cfg.port)
	clientCfg := &ssh.ClientConfig{
		User:              cfg.user,
		Auth:              authMethods,
		HostKeyCallback:   hostKeyCallback,
		HostKeyAlgorithms: preferredHostKeyAlgorithms(cfg.knownHostsPath, addr),
		Timeout:           cfg.timeout,
	}

	client, err := dialSSH(addr, clientCfg)
	if err != nil {
		var keyErr *knownhosts.KeyError
		if errors.As(err, &keyErr) {
			if len(keyErr.Want) > 0 {
				return fmt.Errorf("host key verification failed for %s: remote host key has changed (key mismatch)", addr)
			}
			return fmt.Errorf("host key verification failed for %s: server key is unknown", addr)
		}
		return fmt.Errorf("ssh connection to %s failed: %w", addr, err)
	}
	defer client.Close()

	ch, inReqs, err := client.OpenChannel("session", nil)
	if err != nil {
		return fmt.Errorf("failed to open ssh session: %w", err)
	}
	defer ch.Close()

	ok, err := ch.SendRequest("subsystem", true, ssh.Marshal(struct{ Subsystem string }{"sftp"}))
	if err != nil {
		return fmt.Errorf("failed to start sftp subsystem: %w", err)
	}
	if !ok {
		return errors.New("server rejected sftp subsystem request")
	}

	exitErrCh := make(chan error, 1)
	go func() {
		gotExit := false
		for req := range inReqs {
			switch req.Type {
			case "exit-status":
				var status struct{ Status uint32 }
				var exitErr error
				if err := ssh.Unmarshal(req.Payload, &status); err == nil && status.Status != 0 {
					exitErr = fmt.Errorf("remote sftp subsystem exited with status %d", status.Status)
				}
				if !gotExit {
					gotExit = true
					exitErrCh <- exitErr
				}
			case "exit-signal":
				var sig struct {
					Signal string
					Core   bool
					Msg    string
					Lang   string
				}
				var exitErr error
				if err := ssh.Unmarshal(req.Payload, &sig); err == nil {
					exitErr = fmt.Errorf("remote sftp subsystem terminated by signal %s", sig.Signal)
				} else {
					exitErr = errors.New("remote sftp subsystem terminated by signal")
				}
				if !gotExit {
					gotExit = true
					exitErrCh <- exitErr
				}
			}
			if req.WantReply {
				_ = req.Reply(false, nil)
			}
		}
		if !gotExit {
			exitErrCh <- nil
		}
	}()

	go func() {
		_, _ = io.Copy(ch, stdin)
		_ = ch.CloseWrite()
	}()

	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		_, _ = io.Copy(stdout, ch)
	}()
	go func() {
		defer wg.Done()
		_, _ = io.Copy(stderr, ch.Stderr())
	}()

	wg.Wait()
	select {
	case err := <-exitErrCh:
		return err
	default:
	}

	// Give the server a grace window (covering WAN/mobile RTT) to deliver an in-flight
	// exit-status or exit-signal after EOF before sending CHANNEL_CLOSE to prompt servers
	// that omit exit-status or wait on client close.
	graceTimer := time.NewTimer(exitStatusGrace)
	select {
	case err := <-exitErrCh:
		graceTimer.Stop()
		return err
	case <-graceTimer.C:
	}

	_ = ch.Close()

	closeTimer := time.NewTimer(exitStatusCloseTimeout)
	defer closeTimer.Stop()
	select {
	case err := <-exitErrCh:
		return err
	case <-closeTimer.C:
		return nil
	}
}

func buildAuthMethods(cfg config) ([]ssh.AuthMethod, error) {
	if cfg.identity != "" {
		keyData := []byte(cfg.identity)
		var signer ssh.Signer
		var err error
		if cfg.passphrase != "" {
			signer, err = ssh.ParsePrivateKeyWithPassphrase(keyData, []byte(cfg.passphrase))
		} else {
			signer, err = ssh.ParsePrivateKey(keyData)
		}
		if err != nil {
			return nil, fmt.Errorf("failed to parse private key: %w", err)
		}
		return []ssh.AuthMethod{ssh.PublicKeys(signer)}, nil
	}

	if cfg.password == "" {
		return nil, errors.New("missing SSH password or private key")
	}

	password := cfg.password
	return []ssh.AuthMethod{
		ssh.Password(password),
		ssh.KeyboardInteractive(func(_, _ string, questions []string, _ []bool) ([]string, error) {
			answers := make([]string, len(questions))
			for i := range questions {
				answers[i] = password
			}
			return answers, nil
		}),
	}, nil
}

// preferredHostKeyAlgorithms returns host key types already recorded in known_hosts
// for addr so servers with multiple host keys offer the trusted algorithm first.
func preferredHostKeyAlgorithms(knownHostsPath, addr string) []string {
	f, err := os.Open(knownHostsPath)
	if err != nil {
		return nil
	}
	defer f.Close()

	normalized := knownhosts.Normalize(addr)
	var algos []string
	scanner := bufio.NewScanner(f)
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		marker, hosts, pubKey, _, _, err := ssh.ParseKnownHosts([]byte(line))
		if err != nil || pubKey == nil || marker == "cert-authority" || marker == "revoked" {
			continue
		}
		if slices.Contains(hosts, normalized) {
			algo := pubKey.Type()
			if algo == ssh.KeyAlgoRSA {
				// Prefer SHA-2 RSA signatures over legacy ssh-rsa while remaining compatible.
				for _, rsaAlgo := range []string{ssh.KeyAlgoRSASHA512, ssh.KeyAlgoRSASHA256, ssh.KeyAlgoRSA} {
					if !slices.Contains(algos, rsaAlgo) {
						algos = append(algos, rsaAlgo)
					}
				}
			} else if !slices.Contains(algos, algo) {
				algos = append(algos, algo)
			}
		}
	}
	return algos
}
